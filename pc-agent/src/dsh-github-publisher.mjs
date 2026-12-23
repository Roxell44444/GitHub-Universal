import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

const API = "https://api.github.com";
const MAX_FILES = 500;
const MAX_BYTES = 15 * 1024 * 1024;
const SECRET_PATH = /(^|\/)(\.env($|\.)|id_rsa|id_ed25519|[^/]+\.(pem|key|p12|pfx|keystore))$/i;

function gitBlobSha(bytes) {
  return crypto.createHash("sha1")
    .update(Buffer.from("blob " + bytes.length + "\0"))
    .update(bytes)
    .digest("hex");
}

function safeRelative(relative) {
  const normalized = relative.split(path.sep).join("/");
  if (!normalized || normalized.startsWith("/") ||
      normalized.split("/").some((part) => !part || part === "." || part === ".." || part.toLowerCase() === ".git") ||
      SECRET_PATH.test(normalized)) {
    throw new Error("La publicación contiene una ruta no permitida o un posible secreto: " + normalized.slice(0, 160));
  }
  return normalized;
}

function collectFiles(root) {
  const files = [];
  let total = 0;
  const walk = (directory, prefix = "") => {
    for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
      if (!prefix && entry.name === ".git") continue;
      const absolute = path.join(directory, entry.name);
      const relative = safeRelative(path.join(prefix, entry.name));
      const stat = fs.lstatSync(absolute);
      if (stat.isSymbolicLink()) throw new Error("No se publican enlaces simbólicos: " + relative);
      if (stat.isDirectory()) { walk(absolute, path.join(prefix, entry.name)); continue; }
      if (!stat.isFile()) throw new Error("Tipo de archivo no permitido: " + relative);
      total += stat.size;
      if (total > MAX_BYTES) throw new Error("La publicación supera el límite de 15 MiB.");
      files.push({ path: relative, absolute, size: stat.size, mode: (stat.mode & 0o111) ? "100755" : "100644" });
      if (files.length > MAX_FILES) throw new Error("La publicación supera el límite de 500 archivos.");
    }
  };
  walk(root);
  return files;
}

export async function publishDshWorkspace({ repo, sha, workspace, taskId, token = process.env.GHU_GITHUB_TOKEN, fetchImpl = fetch }) {
  if (!token || typeof token !== "string" || token.length < 20 || /\s/.test(token)) {
    throw new Error("Configura GHU_GITHUB_TOKEN en el PC con permisos Contents: read/write para publicar cambios.");
  }
  if (!/^[A-Za-z0-9_.-]{1,100}\/[A-Za-z0-9_.-]{1,100}$/.test(repo) ||
      !/^[a-f0-9]{40}$/i.test(sha) || !/^[a-f0-9-]{36}$/.test(taskId)) {
    throw new Error("Repositorio, SHA o identificador de tarea no válido.");
  }

  // Validate the entire workspace before making any GitHub API calls.
  // This prevents secret-like paths or symlinks from reaching the publisher API.
  const files = collectFiles(workspace);

  const [owner, name] = repo.split("/");
  const headers = {
    Accept: "application/vnd.github+json",
    Authorization: "Bearer " + token,
    "X-GitHub-Api-Version": "2022-11-28",
    "Content-Type": "application/json",
    "User-Agent": "GitHub-Universal-PC-Agent"
  };
  const api = async (route, method = "GET", body) => {
    const response = await fetchImpl(API + route, {
      method, headers, ...(body === undefined ? {} : { body: JSON.stringify(body) })
    });
    const raw = await response.text();
    let data = {};
    try { data = raw ? JSON.parse(raw) : {}; } catch {}
    if (!response.ok) {
      const message = String(data.message || "GitHub API HTTP " + response.status).slice(0, 500);
      throw new Error("GitHub no pudo publicar los cambios: " + message);
    }
    return data;
  };

  const repository = await api("/repos/" + owner + "/" + name);
  if (repository.private === true || repository.visibility === "private") {
    throw new Error("La publicación automática está limitada a repositorios públicos.");
  }
  const commit = await api("/repos/" + owner + "/" + name + "/git/commits/" + sha);
  const baseTreeSha = commit.tree?.sha;
  if (!/^[a-f0-9]{40}$/i.test(baseTreeSha || "")) throw new Error("No se pudo verificar el árbol base del commit.");
  const baseTree = await api("/repos/" + owner + "/" + name + "/git/trees/" + baseTreeSha + "?recursive=1");
  if (baseTree.truncated) throw new Error("El árbol del repositorio es demasiado grande para una publicación segura.");
  const original = new Map((baseTree.tree || [])
    .filter((entry) => entry.type === "blob")
    .map((entry) => [entry.path, entry.sha]));
  const current = new Set(files.map((file) => file.path));
  const entries = [];

  for (const oldPath of original.keys()) {
    if (!current.has(oldPath)) entries.push({ path: oldPath, mode: "100644", type: "blob", sha: null });
  }

  let changedCount = 0;
  for (const file of files) {
    const bytes = fs.readFileSync(file.absolute);
    const blobSha = gitBlobSha(bytes);
    if (original.get(file.path) === blobSha) continue;
    const blob = await api("/repos/" + owner + "/" + name + "/git/blobs", "POST", {
      content: bytes.toString("base64"), encoding: "base64"
    });
    if (!/^[a-f0-9]{40}$/i.test(blob.sha || "")) throw new Error("GitHub devolvió un blob no válido.");
    entries.push({ path: file.path, mode: file.mode, type: "blob", sha: blob.sha });
    changedCount += 1;
  }
  if (entries.length === 0) throw new Error("DeepSeek no produjo cambios que se puedan publicar.");
  const tree = await api("/repos/" + owner + "/" + name + "/git/trees", "POST", {
    base_tree: baseTreeSha, tree: entries
  });
  const newCommit = await api("/repos/" + owner + "/" + name + "/git/commits", "POST", {
    message: "DeepSeek Harness: cambios de tarea " + taskId.slice(0, 8),
    tree: tree.sha,
    parents: [sha]
  });
  const branch = "dsh/task-" + taskId.slice(0, 8);
  await api("/repos/" + owner + "/" + name + "/git/refs", "POST", {
    ref: "refs/heads/" + branch, sha: newCommit.sha
  });
  return {
    branch,
    commitSha: newCommit.sha,
    changedFiles: entries.length,
    uploadedFiles: changedCount,
    url: "https://github.com/" + repo + "/tree/" + branch
  };
}
