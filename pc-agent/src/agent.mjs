import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import https from "node:https";
import { spawn, spawnSync } from "node:child_process";
import { X509Certificate } from "node:crypto";
import { fileURLToPath } from "node:url";
import { Readable, Transform } from "node:stream";
import { pipeline } from "node:stream/promises";

import { validateJobRequest } from "./validation.mjs";
import { inspectDeepSeekHarness, supportsDshNode } from "./dsh-adapter.mjs";
import { DshTaskManager } from "./dsh-task-manager.mjs";
import { RUNTIMES, createRuntimeCommand, detectRuntimeCommand, buildDockerArgs } from "./runtime-catalog.mjs";
import { selectLinuxReleaseAsset, createReleaseRuntime } from "./release-assets.mjs";
import {
  collectChangedArtifacts,
  hashSourceTree,
  resolveArtifactFile
} from "./artifacts.mjs";

const VERSION = "0.3.0";
const HOST = process.env.GHU_AGENT_HOST || "0.0.0.0";
const PORT = Number(process.env.GHU_AGENT_PORT || 47831);
const HOME_DIR = process.env.GHU_AGENT_HOME || path.join(os.homedir(), ".github-universal-agent");
const JOB_ROOT = path.join(HOME_DIR, "jobs");
const ARTIFACT_ROOT = path.join(JOB_ROOT, "artifacts");
const ARTIFACT_TTL_MS = 24 * 60 * 60 * 1000;
const MAX_BODY_BYTES = 128 * 1024;
const MAX_LOG_CHARS = 256 * 1024;
const MAX_QUEUE = 3;

function ensurePrivateDirectory(directory) {
  fs.mkdirSync(directory, { recursive: true, mode: 0o700 });
  try { fs.chmodSync(directory, 0o700); } catch {}
}

function makeSourceReadable(directory) {
  const entries = fs.readdirSync(directory, { withFileTypes: true });
  for (const entry of entries) {
    const fullPath = path.join(directory, entry.name);
    let stat;
    try { stat = fs.lstatSync(fullPath); } catch { continue; }
    if (stat.isSymbolicLink()) continue;
    if (stat.isDirectory()) {
      fs.chmodSync(fullPath, 0o755);
      makeSourceReadable(fullPath);
    } else if (stat.isFile()) {
      const executable = (stat.mode & 0o111) !== 0;
      fs.chmodSync(fullPath, executable ? 0o755 : 0o644);
    }
  }
  try { fs.chmodSync(directory, 0o755); } catch {}
}

function cleanupStaleArtifacts() {
  ensurePrivateDirectory(ARTIFACT_ROOT);
  const now = Date.now();
  for (const name of fs.readdirSync(ARTIFACT_ROOT)) {
    const target = path.join(ARTIFACT_ROOT, name);
    try {
      const stat = fs.lstatSync(target);
      if (!stat.isDirectory() || stat.isSymbolicLink()) continue;
      if (now - stat.mtimeMs > ARTIFACT_TTL_MS) {
        fs.rmSync(target, { recursive: true, force: true });
      }
    } catch {}
  }
}

function scheduleArtifactCleanup(directory) {
  const timer = setTimeout(() => {
    try { fs.rmSync(directory, { recursive: true, force: true }); } catch {}
  }, ARTIFACT_TTL_MS);
  timer.unref?.();
}

function sendArtifact(response, resolved) {
  const filename = path.basename(resolved.artifact.path).replace(/["\\\r\n]/g, "_");
  response.writeHead(200, {
    "content-type": "application/octet-stream",
    "content-length": resolved.artifact.size,
    "content-disposition": 'attachment; filename="' + filename + '"',
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "x-artifact-sha256": resolved.artifact.sha256
  });
  const stream = fs.createReadStream(resolved.path);
  stream.on("error", () => response.destroy());
  stream.pipe(response);
}

function runSync(command, args, options = {}) {
  const result = spawnSync(command, args, {
    encoding: "utf8",
    windowsHide: true,
    timeout: options.timeoutMs || 30_000,
    stdio: ["ignore", "pipe", "pipe"],
    env: options.env || process.env
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    const detail = String(result.stderr || result.stdout || "").slice(-3000);
    throw new Error(command + " failed: " + detail);
  }
  return String(result.stdout || "");
}

function ensureTlsAndToken() {
  ensurePrivateDirectory(HOME_DIR);
  const keyPath = path.join(HOME_DIR, "agent-key.pem");
  const certPath = path.join(HOME_DIR, "agent-cert.pem");
  const tokenPath = path.join(HOME_DIR, "agent-token.txt");
  let generatedPairing = false;

  if (!fs.existsSync(keyPath) || !fs.existsSync(certPath)) {
    runSync("openssl", [
      "req", "-x509", "-newkey", "rsa:3072",
      "-keyout", keyPath,
      "-out", certPath,
      "-days", "365",
      "-nodes",
      "-subj", "/CN=GitHub Universal PC Agent"
    ]);
    try { fs.chmodSync(keyPath, 0o600); } catch {}
    try { fs.chmodSync(certPath, 0o600); } catch {}
  }

  if (!fs.existsSync(tokenPath)) {
    fs.writeFileSync(
      tokenPath,
      crypto.randomBytes(32).toString("base64url") + "\n",
      { mode: 0o600 }
    );
    try { fs.chmodSync(tokenPath, 0o600); } catch {}
    generatedPairing = true;
  }

  const certificatePem = fs.readFileSync(certPath, "utf8");
  const certificate = new X509Certificate(certificatePem);
  const fingerprint = certificate.fingerprint256.replaceAll(":", "").toLowerCase();
  const token = fs.readFileSync(tokenPath, "utf8").trim();
  if (token.length < 40) throw new Error("Agent pairing token is invalid.");

  return {
    key: fs.readFileSync(keyPath),
    cert: fs.readFileSync(certPath),
    fingerprint,
    token,
    generatedPairing,
    tokenPath
  };
}

function requestEnvironment(workDirectory) {
  const env = {
    GIT_CONFIG_NOSYSTEM: "1",
    GIT_TERMINAL_PROMPT: "0",
    GIT_OPTIONAL_LOCKS: "0",
    HOME: workDirectory,
    LC_ALL: "C"
  };
  for (const name of ["PATH", "SystemRoot", "WINDIR", "TEMP", "TMP", "TMPDIR"]) {
    if (process.env[name]) env[name] = process.env[name];
  }
  return env;
}

function runLimited(command, args, options = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, {
      cwd: options.cwd,
      env: options.env || process.env,
      windowsHide: true,
      stdio: ["ignore", "pipe", "pipe"]
    });
    let stdout = "";
    let stderr = "";
    let settled = false;
    const maxChars = options.maxChars || MAX_LOG_CHARS;
    const timeoutMs = options.timeoutMs || 60_000;

    const append = (current, chunk) => {
      const available = Math.max(0, maxChars - current.length);
      if (available === 0) return current;
      return current + chunk.toString("utf8", 0, Math.min(chunk.length, available));
    };
    child.stdout.on("data", (chunk) => { stdout = append(stdout, chunk); });
    child.stderr.on("data", (chunk) => { stderr = append(stderr, chunk); });

    const timer = setTimeout(() => {
      if (settled) return;
      child.kill("SIGTERM");
      const forceTimer = setTimeout(() => child.kill("SIGKILL"), 3000);
      forceTimer.unref?.();
      settled = true;
      reject(new Error(command + " exceeded its time limit"));
    }, timeoutMs);
    timer.unref?.();

    child.on("error", (error) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(error);
    });
    child.on("close", (code, signal) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (code !== 0) {
        const error = new Error(
          command + " exited with " + String(code) +
          (signal ? " (" + signal + ")" : "") + ": " + stderr.slice(-3000)
        );
        error.stdout = stdout;
        error.stderr = stderr;
        error.exitCode = code;
        reject(error);
      } else {
        resolve({ stdout, stderr, exitCode: code });
      }
    });
  });
}

async function fetchLatestRelease(repo) {
  const response = await fetch("https://api.github.com/repos/" + repo + "/releases/latest", {
    headers: {
      "accept": "application/vnd.github+json",
      "user-agent": "GitHub-Universal-PC-Agent/" + VERSION,
      "x-github-api-version": "2022-11-28"
    },
    signal: AbortSignal.timeout(20_000)
  });
  if (response.status === 404) return null;
  if (!response.ok) {
    throw new Error("GitHub release lookup failed with HTTP " + response.status + ".");
  }
  const release = await response.json();
  if (!release || typeof release.tag_name !== "string" || !Array.isArray(release.assets)) {
    return null;
  }
  return release;
}

function dockerLinuxArchitecture() {
  const result = spawnSync("docker", [
    "info", "--format", "{{.OSType}} {{.Architecture}}"
  ], { encoding: "utf8", windowsHide: true, timeout: 30_000 });
  if (result.status !== 0) return null;
  const parts = String(result.stdout || "").trim().toLowerCase().split(/\\s+/);
  return parts.length === 2 && parts[0] === "linux" ? parts[1] : null;
}

async function sha256File(filePath) {
  const digest = crypto.createHash("sha256");
  for await (const chunk of fs.createReadStream(filePath)) digest.update(chunk);
  return digest.digest("hex");
}

async function downloadReleaseAsset(asset, destination) {
  const url = new URL(asset.browser_download_url);
  if (url.protocol !== "https:" || url.hostname !== "github.com") {
    throw new Error("The selected release asset is not hosted on GitHub HTTPS.");
  }
  if (!Number.isFinite(asset.size) || asset.size <= 0 || asset.size > 128 * 1024 * 1024) {
    throw new Error("The selected release asset exceeds the 128 MiB download limit.");
  }
  const response = await fetch(url, {
    headers: { "user-agent": "GitHub-Universal-PC-Agent/" + VERSION },
    signal: AbortSignal.timeout(600_000)
  });
  if (!response.ok || !response.body) {
    throw new Error("GitHub release asset download failed with HTTP " + response.status + ".");
  }
  const finalUrl = new URL(response.url || url.href);
  const allowedHosts = new Set([
    "github.com",
    "release-assets.githubusercontent.com",
    "objects.githubusercontent.com",
    "github-releases.githubusercontent.com"
  ]);
  if (finalUrl.protocol !== "https:" || !allowedHosts.has(finalUrl.hostname)) {
    throw new Error("GitHub redirected the release asset to an untrusted host.");
  }
  const declaredLength = Number(response.headers.get("content-length") || 0);
  if (declaredLength > 128 * 1024 * 1024 || declaredLength > asset.size) {
    throw new Error("GitHub release asset exceeds its declared size limit.");
  }
  let downloadedBytes = 0;
  const sizeGuard = new Transform({
    transform(chunk, _encoding, callback) {
      downloadedBytes += chunk.length;
      if (downloadedBytes > asset.size || downloadedBytes > 128 * 1024 * 1024) {
        callback(new Error("GitHub release asset exceeded the declared download size."));
      } else {
        callback(null, chunk);
      }
    }
  });
  await pipeline(
    Readable.fromWeb(response.body),
    sizeGuard,
    fs.createWriteStream(destination, { flags: "wx", mode: 0o600 })
  );
  const stat = fs.statSync(destination);
  if (stat.size !== asset.size || stat.size > 128 * 1024 * 1024) {
    throw new Error("Downloaded release asset size does not match GitHub metadata.");
  }
  const sha256 = await sha256File(destination);
  if (typeof asset.digest === "string" && asset.digest.startsWith("sha256:") &&
      asset.digest.slice(7).toLowerCase() !== sha256) {
    throw new Error("GitHub release asset SHA-256 verification failed.");
  }
  return sha256;
}

function publicJob(job) {
  return {
    id: job.id,
    repo: job.request.repo,
    sha: job.request.sha,
    runtime: job.runtime || job.request.runtime,
    entrypoint: job.entrypoint || job.request.entrypoint,
    status: job.status,
    createdAt: job.createdAt,
    startedAt: job.startedAt || null,
    completedAt: job.completedAt || null,
    exitCode: job.exitCode ?? null,
    timedOut: Boolean(job.timedOut),
    allowNetwork: job.request.allowNetwork,
    stdout: job.stdout,
    stderr: job.stderr,
    error: job.error || null,
    artifacts: job.artifacts || [],
    artifactsTruncated: Boolean(job.artifactsTruncated),
    release: job.release || null
  };
}

class JobManager {
  constructor() {
    this.jobs = new Map();
    this.queue = [];
    this.active = false;
  }

  pruneHistory() {
    const now = Date.now();
    const terminal = [...this.jobs.values()]
      .filter((job) => ["completed", "failed", "cancelled"].includes(job.status))
      .sort((left, right) => Date.parse(left.completedAt || left.createdAt) -
        Date.parse(right.completedAt || right.createdAt));

    for (const job of terminal) {
      const finishedAt = Date.parse(job.completedAt || job.createdAt);
      if (now - finishedAt > ARTIFACT_TTL_MS || this.jobs.size > 250) {
        this.jobs.delete(job.id);
        if (job.outputDirectory) {
          try { fs.rmSync(job.outputDirectory, { recursive: true, force: true }); } catch {}
        }
      }
    }
  }

  submit(request) {
    this.pruneHistory();
    const waiting = [...this.jobs.values()].filter((job) =>
      ["queued", "preparing", "running"].includes(job.status)
    ).length;
    if (waiting >= MAX_QUEUE) throw new Error("PC agent queue is full; try again after a job finishes.");

    const job = {
      id: crypto.randomUUID(),
      request,
      status: "queued",
      createdAt: new Date().toISOString(),
      stdout: "",
      stderr: "",
      error: null,
      cancelled: false
    };
    this.jobs.set(job.id, job);
    this.queue.push(job.id);
    this.pump();
    return publicJob(job);
  }

  get(id) {
    const job = this.jobs.get(id);
    return job ? publicJob(job) : null;
  }

  async cancel(id) {
    const job = this.jobs.get(id);
    if (!job) return null;
    if (["completed", "failed", "cancelled"].includes(job.status)) return publicJob(job);

    job.cancelled = true;
    job.status = "cancelled";
    job.completedAt = new Date().toISOString();
    if (job.containerName) {
      spawn("docker", ["kill", job.containerName], { windowsHide: true, stdio: "ignore" });
    }
    if (job.dockerProcess) job.dockerProcess.kill("SIGTERM");
    return publicJob(job);
  }

  pump() {
    if (this.active) return;
    const id = this.queue.shift();
    if (!id) return;
    const job = this.jobs.get(id);
    if (!job || job.cancelled) {
      this.pump();
      return;
    }

    this.active = true;
    this.execute(job).catch((error) => {
      if (!job.cancelled) {
        job.status = "failed";
        job.error = String(error?.message || error).slice(0, 4000);
        job.completedAt = new Date().toISOString();
        if (error?.stdout) job.stdout = String(error.stdout).slice(0, MAX_LOG_CHARS);
        if (error?.stderr) job.stderr = String(error.stderr).slice(0, MAX_LOG_CHARS);
      }
    }).finally(() => {
      this.active = false;
      this.pump();
    });
  }

  async execute(job) {
    const request = job.request;
    const workDirectory = fs.mkdtempSync(path.join(JOB_ROOT, "job-"));
    const sourceDirectory = path.join(workDirectory, "source");
    const emptyTemplate = path.join(workDirectory, "empty-git-template");
    const outputDirectory = path.join(ARTIFACT_ROOT, job.id);
    fs.mkdirSync(sourceDirectory, { recursive: true, mode: 0o700 });
    fs.mkdirSync(emptyTemplate, { recursive: true, mode: 0o700 });
    fs.mkdirSync(outputDirectory, { recursive: true, mode: 0o700 });
    try { fs.chmodSync(outputDirectory, 0o777); } catch {}
    const env = requestEnvironment(workDirectory);
    const hookConfig = ["-c", "core.hooksPath=" + emptyTemplate];
    job.workDirectory = workDirectory;
    job.outputDirectory = outputDirectory;
    job.artifacts = [];
    job.artifactsTruncated = false;
    job.status = "preparing";

    try {
      await runLimited("git", ["init", "--quiet", "--template=" + emptyTemplate], {
        cwd: sourceDirectory, env, timeoutMs: 30_000
      });
      await runLimited("git", [
        ...hookConfig,
        "-c", "protocol.file.allow=never",
        "remote", "add", "origin",
        "https://github.com/" + request.repo + ".git"
      ], { cwd: sourceDirectory, env, timeoutMs: 30_000 });
      await runLimited("git", [
        ...hookConfig,
        "-c", "protocol.file.allow=never",
        "fetch", "--depth=1", "--no-recurse-submodules", "origin", request.sha
      ], { cwd: sourceDirectory, env, timeoutMs: 120_000 });
      await runLimited("git", [
        ...hookConfig,
        "checkout", "--quiet", "--detach", "FETCH_HEAD"
      ], { cwd: sourceDirectory, env, timeoutMs: 30_000 });

      const resolved = (await runLimited("git", ["rev-parse", "HEAD"], {
        cwd: sourceDirectory, env, timeoutMs: 15_000
      })).stdout.trim().toLowerCase();
      if (resolved !== request.sha) throw new Error("Fetched source did not resolve to the requested commit SHA.");
      if (job.cancelled) return;

      // Read the tracked tree while the local Git metadata still exists.
      // The snapshot is pinned to the checked-out commit and submodules are disabled.
      const trackedPaths = (await runLimited("git", ["ls-tree", "-r", "--name-only", "HEAD"], {
        cwd: sourceDirectory, env, timeoutMs: 15_000
      })).stdout.split(/\r?\n/).filter(Boolean);

      // Keep only the immutable source snapshot in the container, without its Git metadata.
      fs.rmSync(path.join(sourceDirectory, ".git"), { recursive: true, force: true });
      makeSourceReadable(sourceDirectory);
      const baseline = hashSourceTree(sourceDirectory);
      job.sourceBytes = baseline.totalBytes;
      const manifestNames = [];
      const rootManifests = [
        "requirements.txt", "pyproject.toml", "package.json", "package-lock.json",
        "npm-shrinkwrap.json", "go.mod", "Cargo.toml", "composer.json", "Gemfile",
        "pubspec.yaml", "Package.swift", "Project.toml", "renv.lock", "pom.xml"
      ];
      for (const name of rootManifests) {
        if (fs.existsSync(path.join(sourceDirectory, name))) manifestNames.push(name);
      }
      if (trackedPaths.some((entry) => entry.toLowerCase().endsWith(".csproj"))) {
        manifestNames.push(".csproj");
      }
      let runtime;
      if (request.runtime === "auto") {
        try {
          runtime = detectRuntimeCommand(sourceDirectory, trackedPaths, request.args, {
            installDependencies: request.installDependencies
          });
        } catch (detectionError) {
          const architecture = dockerLinuxArchitecture();
          const release = architecture ? await fetchLatestRelease(request.repo) : null;
          const selectedAsset = release
            ? selectLinuxReleaseAsset(release.assets, architecture)
            : null;
          if (!release || !selectedAsset) {
            throw new Error(
              String(detectionError?.message || detectionError) +
              (architecture
                ? " No matching Linux binary was found in the latest GitHub Release for " + architecture + "."
                : " A Linux Docker environment is required for automatic release fallback.")
            );
          }
          const assetPath = path.join(sourceDirectory, ".github-universal-release-asset");
          const assetSha256 = await downloadReleaseAsset(selectedAsset.asset, assetPath);
          const kind = selectedAsset.kind;
          try { fs.chmodSync(assetPath, kind === "binary" ? 0o755 : 0o644); } catch {}
          baseline.hashes.set(".github-universal-release-asset", assetSha256);
          baseline.totalBytes += fs.statSync(assetPath).size;
          job.release = {
            tag: release.tag_name,
            asset: selectedAsset.asset.name,
            sha256: assetSha256
          };
          runtime = createReleaseRuntime(selectedAsset, request.args);
        }
      } else {
        runtime = createRuntimeCommand(
          request.runtime,
          request.entrypoint,
          request.args,
          manifestNames,
          { installDependencies: request.installDependencies }
        );
      }
      job.runtime = runtime.runtimeName || request.runtime;
      job.entrypoint = runtime.entrypoint || request.entrypoint;
      await this.ensureImage(runtime.image, job);
      if (job.cancelled) return;

      const containerName = "ghu-" + job.id.replaceAll("-", "").slice(0, 24);
      job.containerName = containerName;
      const dockerArgs = buildDockerArgs({
        containerName,
        image: runtime.image,
        sourceDirectory,
        outputDirectory,
        command: runtime.command,
        setupCommands: runtime.setupCommands,
        memoryMiB: request.memoryMiB,
        cpus: request.cpus,
        allowNetwork: request.allowNetwork
      });
      job.status = "running";
      job.startedAt = new Date().toISOString();

      await new Promise((resolve, reject) => {
        const child = spawn("docker", dockerArgs, {
          windowsHide: true,
          stdio: ["ignore", "pipe", "pipe"]
        });
        job.dockerProcess = child;
        let stdout = "";
        let stderr = "";
        let settled = false;

        const append = (current, chunk) => {
          const available = Math.max(0, MAX_LOG_CHARS - current.length);
          if (available === 0) return current;
          return current + chunk.toString("utf8", 0, Math.min(chunk.length, available));
        };
        child.stdout.on("data", (chunk) => { stdout = append(stdout, chunk); });
        child.stderr.on("data", (chunk) => { stderr = append(stderr, chunk); });

        const timer = setTimeout(() => {
          if (settled) return;
          job.timedOut = true;
          spawn("docker", ["kill", containerName], { windowsHide: true, stdio: "ignore" });
          child.kill("SIGTERM");
          const forceTimer = setTimeout(() => child.kill("SIGKILL"), 3000);
          forceTimer.unref?.();
        }, request.timeoutSeconds * 1000);
        timer.unref?.();

        child.on("error", (error) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          reject(error);
        });
        child.on("close", (code, signal) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          job.dockerProcess = null;
          job.stdout = stdout;
          job.stderr = stderr;
          job.exitCode = code;
          job.completedAt = new Date().toISOString();
          if (job.cancelled) {
            job.status = "cancelled";
          } else if (job.timedOut) {
            job.status = "failed";
            job.error = "Execution exceeded the configured timeout.";
          } else if (code === 0) {
            job.status = "completed";
          } else {
            job.status = "failed";
            job.error = "Container exited with code " + String(code) +
              (signal ? " (" + signal + ")" : "");
          }
          try {
            const result = collectChangedArtifacts(sourceDirectory, outputDirectory, baseline.hashes);
            job.artifacts = result.artifacts;
            job.artifactsTruncated = result.truncated;
            job.artifactsBytes = result.totalBytes;
            try { fs.chmodSync(outputDirectory, 0o700); } catch {}
            if (result.artifacts.length > 0) scheduleArtifactCleanup(outputDirectory);
            else fs.rmSync(outputDirectory, { recursive: true, force: true });
          } catch (artifactError) {
            job.artifactError = String(artifactError?.message || artifactError).slice(0, 1000);
          }
          resolve();
        });
      });
    } finally {
      if (job.containerName) {
        spawn("docker", ["rm", "-f", job.containerName], { windowsHide: true, stdio: "ignore" });
      }
      if (!job.artifacts || job.artifacts.length === 0) {
        try { fs.rmSync(outputDirectory, { recursive: true, force: true }); } catch {}
      } else {
        try { fs.chmodSync(outputDirectory, 0o700); } catch {}
      }
      try { fs.rmSync(workDirectory, { recursive: true, force: true }); } catch {}
      if (job.status === "preparing") {
        job.status = job.cancelled ? "cancelled" : "failed";
        job.completedAt = new Date().toISOString();
      }
    }
  }

  async ensureImage(image, job) {
    const check = spawnSync("docker", ["image", "inspect", image], {
      encoding: "utf8",
      windowsHide: true,
      timeout: 30_000
    });
    if (check.status === 0) return;
    job.status = "preparing";
    if (image.startsWith("github-universal/")) {
      const agentDirectory = path.dirname(fileURLToPath(import.meta.url));
      const dockerFilename = image.startsWith("github-universal/wasmtime:")
        ? "wasmtime.Dockerfile"
        : image.startsWith("github-universal/toolbox:")
          ? "toolbox.Dockerfile"
          : null;
      if (!dockerFilename) throw new Error("No local build recipe is registered for image " + image);
      const dockerfile = path.join(agentDirectory, "..", "docker", dockerFilename);
      await runLimited("docker", [
        "build", "--pull", "--file", dockerfile, "--tag", image, path.dirname(dockerfile)
      ], { timeoutMs: 900_000, maxChars: 24 * 1024 });
    } else {
      await runLimited("docker", ["pull", image], { timeoutMs: 300_000, maxChars: 24 * 1024 });
    }
  }
}

function readJson(request) {
  return new Promise((resolve, reject) => {
    let bytes = 0;
    const chunks = [];
    request.on("data", (chunk) => {
      bytes += chunk.length;
      if (bytes > MAX_BODY_BYTES) {
        reject(new Error("Request body exceeds 32 KiB"));
        request.destroy();
        return;
      }
      chunks.push(chunk);
    });
    request.on("end", () => {
      try { resolve(JSON.parse(Buffer.concat(chunks).toString("utf8"))); }
      catch { reject(new Error("Request body is not valid JSON")); }
    });
    request.on("error", reject);
  });
}

function sendJson(response, statusCode, value) {
  const body = Buffer.from(JSON.stringify(value));
  response.writeHead(statusCode, {
    "content-type": "application/json; charset=utf-8",
    "content-length": body.length,
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  response.end(body);
}

function authorize(request, expectedToken) {
  const header = request.headers.authorization || "";
  const supplied = header.startsWith("Bearer ") ? header.slice(7) : "";
  const a = Buffer.from(supplied);
  const b = Buffer.from(expectedToken);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

async function handleRequest(request, response, manager, dshManager, token) {
  const url = new URL(request.url || "/", "https://localhost");
  if (request.method === "GET" && url.pathname === "/v1/health") {
    return sendJson(response, 200, {
      ok: true,
      name: "GitHub Universal PC Agent",
      version: VERSION
    });
  }

  if (!authorize(request, token)) {
    return sendJson(response, 401, { error: "Unauthorized" });
  }

  if (request.method === "GET" && url.pathname === "/v1/dsh/status") {
    const status = inspectDeepSeekHarness();
    const taskUnavailable = dshManager.availability(status);
    return sendJson(response, 200, {
      ...status,
      taskExecution: {
        available: taskUnavailable === null,
        enabled: process.env.GHU_DSH_ENABLED === "true",
        configuredHome: Boolean(process.env.GHU_DSH_HOME),
        publishingAvailable: Boolean(process.env.GHU_GITHUB_TOKEN),
        nodeSupported: supportsDshNode(process.versions.node),
        message: taskUnavailable || "El ejecutor SDK está configurado; las tareas se ejecutan en workspaces temporales y requieren aprobación individual."
      }
    });
  }

  if (request.method === "POST" && url.pathname === "/v1/dsh/tasks") {
    try {
      const input = await readJson(request);
      return sendJson(response, 202, dshManager.create(input));
    } catch (error) {
      return sendJson(response, 400, { error: String(error?.message || error) });
    }
  }

  const dshTaskMatch = url.pathname.match(/^\/v1\/dsh\/tasks\/([a-f0-9-]{36})$/);
  if (dshTaskMatch && request.method === "GET") {
    const task = dshManager.get(dshTaskMatch[1]);
    return task ? sendJson(response, 200, task) : sendJson(response, 404, { error: "DeepSeek task not found" });
  }
  if (dshTaskMatch && request.method === "DELETE") {
    const task = await dshManager.cancel(dshTaskMatch[1]);
    return task ? sendJson(response, 200, task) : sendJson(response, 404, { error: "DeepSeek task not found" });
  }

  const dshDiffMatch = url.pathname.match(/^\/v1\/dsh\/tasks\/([a-f0-9-]{36})\/diff$/);
  if (dshDiffMatch && request.method === "GET") {
    const diff = await dshManager.diff(dshDiffMatch[1]);
    return diff !== null ? sendJson(response, 200, diff) : sendJson(response, 404, { error: "DeepSeek task workspace not found" });
  }

  const dshPublishMatch = url.pathname.match(/^\/v1\/dsh\/tasks\/([a-f0-9-]{36})\/publish$/);
  if (dshPublishMatch && request.method === "POST") {
    try {
      const input = await readJson(request);
      if (input.confirm !== true) throw new Error("La publicación requiere confirmación explícita.");
      const result = await dshManager.publish(dshPublishMatch[1]);
      return result ? sendJson(response, 201, result) : sendJson(response, 404, { error: "DeepSeek task not found" });
    } catch (error) {
      return sendJson(response, 400, { error: String(error?.message || error) });
    }
  }

  const dshApprovalMatch = url.pathname.match(/^\/v1\/dsh\/tasks\/([a-f0-9-]{36})\/approvals\/([a-f0-9-]{36})$/);
  if (dshApprovalMatch && request.method === "POST") {
    try {
      const input = await readJson(request);
      if (typeof input.approved !== "boolean") throw new Error("approved must be a boolean.");
      const decision = dshManager.decide(dshApprovalMatch[1], dshApprovalMatch[2], input.approved);
      return decision ? sendJson(response, 200, decision) : sendJson(response, 404, { error: "Pending approval not found" });
    } catch (error) {
      return sendJson(response, 400, { error: String(error?.message || error) });
    }
  }

  if (request.method === "GET" && url.pathname === "/v1/engines") {
    return sendJson(response, 200, {
      engines: Object.entries(RUNTIMES).map(([id, runtime]) => ({
        id,
        name: runtime.label,
        image: runtime.image
      }))
    });
  }

  if (request.method === "POST" && url.pathname === "/v1/jobs") {
    try {
      const input = await readJson(request);
      const job = manager.submit(validateJobRequest(input));
      return sendJson(response, 202, job);
    } catch (error) {
      return sendJson(response, 400, { error: String(error?.message || error) });
    }
  }

  const artifactListMatch = url.pathname.match(/^\/v1\/jobs\/([a-f0-9-]{36})\/files$/);
  if (artifactListMatch && request.method === "GET") {
    const job = manager.jobs.get(artifactListMatch[1]);
    if (!job) return sendJson(response, 404, { error: "Job not found" });
    return sendJson(response, 200, {
      jobId: job.id,
      artifacts: job.artifacts || [],
      truncated: Boolean(job.artifactsTruncated),
      totalBytes: job.artifactsBytes || 0,
      error: job.artifactError || null
    });
  }

  const artifactDownloadMatch = url.pathname.match(/^\/v1\/jobs\/([a-f0-9-]{36})\/file$/);
  if (artifactDownloadMatch && request.method === "GET") {
    const job = manager.jobs.get(artifactDownloadMatch[1]);
    if (!job || !job.outputDirectory) return sendJson(response, 404, { error: "Job output not found" });
    const relativePath = url.searchParams.get("path") || "";
    try {
      const resolved = resolveArtifactFile(job.outputDirectory, relativePath, job.artifacts || []);
      return sendArtifact(response, resolved);
    } catch (error) {
      return sendJson(response, 404, { error: String(error?.message || error) });
    }
  }

  const match = url.pathname.match(/^\/v1\/jobs\/([a-f0-9-]{36})$/);
  if (match && request.method === "GET") {
    const job = manager.get(match[1]);
    return job ? sendJson(response, 200, job) : sendJson(response, 404, { error: "Job not found" });
  }
  if (match && request.method === "DELETE") {
    const job = await manager.cancel(match[1]);
    return job ? sendJson(response, 200, job) : sendJson(response, 404, { error: "Job not found" });
  }
  return sendJson(response, 404, { error: "Endpoint not found" });
}

async function main() {
  ensurePrivateDirectory(JOB_ROOT);
  cleanupStaleArtifacts();
  const pairing = ensureTlsAndToken();
  const manager = new JobManager();
  const dshManager = new DshTaskManager();
  const server = https.createServer({ key: pairing.key, cert: pairing.cert }, (request, response) => {
    handleRequest(request, response, manager, dshManager, pairing.token).catch((error) => {
      if (!response.headersSent) sendJson(response, 500, { error: "Internal agent error" });
      else response.destroy();
      process.stderr.write(String(error?.stack || error) + "\n");
    });
  });

  server.listen(PORT, HOST, () => {
    process.stdout.write("GitHub Universal PC Agent " + VERSION + "\n");
    process.stdout.write("Listening: https://" + HOST + ":" + PORT + "\n");
    process.stdout.write("TLS certificate SHA-256: " + pairing.fingerprint + "\n");
    process.stdout.write("Agent token file: " + pairing.tokenPath + "\n");
    if (pairing.generatedPairing) {
      process.stdout.write("PAIRING TOKEN (copy it into the Android app now): " + pairing.token + "\n");
    } else {
      process.stdout.write("Pairing token already exists; read it locally from the token file.\n");
    }
    process.stdout.write("Do not port-forward this agent to the public internet. Prefer a trusted LAN or VPN.\n");
  });

  const shutdown = () => {
    server.close(() => process.exit(0));
    for (const job of manager.jobs.values()) {
      if (job.containerName) {
        spawn("docker", ["kill", job.containerName], { windowsHide: true, stdio: "ignore" });
      }
    }
  };
  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((error) => {
    process.stderr.write(String(error?.stack || error) + "\n");
    process.exitCode = 1;
  });
}
