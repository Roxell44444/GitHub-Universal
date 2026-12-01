import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

export const MAX_ARTIFACT_FILES = 250;
export const MAX_ARTIFACT_BYTES = 100 * 1024 * 1024;
export const MAX_SOURCE_BYTES = 256 * 1024 * 1024;
const GENERATED_DEPENDENCY_DIRS = new Set([
  "node_modules", ".venv", "venv", "__pycache__", "vendor",
  ".dart_tool", ".pub-cache", ".build", "target", "bin", "obj",
  ".gradle", "build", ".swiftpm", ".pytest_cache"
]);

export function validateOutputPath(value) {
  if (typeof value !== "string") throw new Error("Output path must be a string");
  const normalized = value.replaceAll("\\", "/");
  if (
    normalized.length === 0 ||
    normalized.length > 240 ||
    normalized.startsWith("/") ||
    /^[a-zA-Z]:/.test(normalized) ||
    normalized.includes("\0") ||
    normalized.split("/").some((part) => part === "" || part === "." || part === "..")
  ) throw new Error("Output path is not a safe relative path");
  return normalized;
}

function walkRegularFiles(root, callback) {
  const stack = [{ directory: root, relative: "" }];
  while (stack.length) {
    const current = stack.pop();
    let entries = [];
    try { entries = fs.readdirSync(current.directory, { withFileTypes: true }); } catch { continue; }
    for (const entry of entries) {
      const fullPath = path.join(current.directory, entry.name);
      const relative = current.relative ? current.relative + "/" + entry.name : entry.name;
      let stat;
      try { stat = fs.lstatSync(fullPath); } catch { continue; }
      if (stat.isSymbolicLink()) continue;
      if (stat.isDirectory()) {
        if (!GENERATED_DEPENDENCY_DIRS.has(entry.name.toLowerCase())) {
          stack.push({ directory: fullPath, relative });
        }
      }
      else if (stat.isFile()) callback(fullPath, relative, stat);
    }
  }
}

function hashFile(filePath) {
  return crypto.createHash("sha256").update(fs.readFileSync(filePath)).digest("hex");
}

export function hashSourceTree(sourceDirectory, maxBytes = MAX_SOURCE_BYTES) {
  const hashes = new Map();
  let totalBytes = 0;
  let files = 0;
  walkRegularFiles(sourceDirectory, (file, relative, stat) => {
    if (relative === ".git" || relative.startsWith(".git/")) return;
    totalBytes += stat.size;
    files += 1;
    if (totalBytes > maxBytes) throw new Error("Source repository exceeds the 256 MiB execution preparation limit.");
    hashes.set(relative, hashFile(file));
  });
  return { hashes, totalBytes, files };
}

function removeEmptyDirectories(root) {
  const directories = [];
  const stack = [root];
  while (stack.length) {
    const current = stack.pop();
    let entries = [];
    try { entries = fs.readdirSync(current, { withFileTypes: true }); } catch { continue; }
    for (const entry of entries) {
      const child = path.join(current, entry.name);
      let stat;
      try { stat = fs.lstatSync(child); } catch { continue; }
      if (stat.isDirectory() && !stat.isSymbolicLink()) {
        stack.push(child);
        directories.push(child);
      }
    }
  }
  for (const directory of directories.reverse()) {
    try {
      if (fs.readdirSync(directory).length === 0) fs.rmdirSync(directory);
      else fs.chmodSync(directory, 0o700);
    } catch {}
  }
}

export function collectChangedArtifacts(sourceDirectory, outputDirectory, baselineHashes, options = {}) {
  const maxFiles = options.maxFiles ?? MAX_ARTIFACT_FILES;
  const maxBytes = options.maxBytes ?? MAX_ARTIFACT_BYTES;
  const artifacts = [];
  let totalBytes = 0;
  let truncated = false;
  walkRegularFiles(outputDirectory, (file, rawRelative, stat) => {
    let relative;
    try { relative = validateOutputPath(rawRelative); }
    catch { try { fs.rmSync(file, { force: true }); } catch {} return; }
    if (relative === ".git" || relative.startsWith(".git/")) {
      try { fs.rmSync(file, { force: true }); } catch {}
      return;
    }
    let digest;
    try { digest = hashFile(file); } catch { return; }
    if (baselineHashes.get(relative) === digest) {
      try { fs.rmSync(file, { force: true }); } catch {}
      return;
    }
    if (artifacts.length >= maxFiles || totalBytes + stat.size > maxBytes) {
      truncated = true;
      try { fs.rmSync(file, { force: true }); } catch {}
      return;
    }
    totalBytes += stat.size;
    try { fs.chmodSync(file, 0o600); } catch {}
    artifacts.push({ path: relative, size: stat.size, sha256: digest });
  });
  removeEmptyDirectories(outputDirectory);
  return { artifacts: artifacts.sort((a, b) => a.path.localeCompare(b.path)), totalBytes, truncated };
}

export function resolveArtifactFile(outputDirectory, relativePath, artifactManifest) {
  const normalized = validateOutputPath(relativePath);
  const allowed = artifactManifest.find((artifact) => artifact.path === normalized);
  if (!allowed) throw new Error("Artifact not found");
  const base = fs.realpathSync(outputDirectory);
  const candidate = path.resolve(base, ...normalized.split("/"));
  if (candidate !== base && !candidate.startsWith(base + path.sep)) throw new Error("Artifact path escapes the output directory");
  let current = base;
  for (const part of normalized.split("/")) {
    current = path.join(current, part);
    const stat = fs.lstatSync(current);
    if (stat.isSymbolicLink()) throw new Error("Symbolic links are not downloadable artifacts");
    if (current !== candidate && !stat.isDirectory()) throw new Error("Artifact path contains a non-directory component");
  }
  const stat = fs.lstatSync(candidate);
  if (!stat.isFile() || stat.size !== allowed.size) throw new Error("Artifact no longer matches its manifest");
  if (hashFile(candidate) !== allowed.sha256) throw new Error("Artifact integrity check failed");
  return { path: candidate, artifact: allowed };
}
