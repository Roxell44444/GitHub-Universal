import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import crypto from "node:crypto";
import { spawn } from "node:child_process";
import { runDeepSeekHarnessTask } from "./dsh-sdk-runner.mjs";
import { publishDshWorkspace } from "./dsh-github-publisher.mjs";
import { inspectDeepSeekHarness, supportsDshNode } from "./dsh-adapter.mjs";

const SHA_RE = /^[a-f0-9]{40}$/i;
const REPO_RE = /^[A-Za-z0-9_.-]{1,100}\/[A-Za-z0-9_.-]{1,100}$/;
const MAX_TASKS = 1;
const MAX_DIFF_CHARS = 16 * 1024;
const MAX_NEW_FILE_BYTES = 16 * 1024;
const MAX_NEW_FILES = 40;
const TASK_TTL_MS = 24 * 60 * 60 * 1000;

function run(command, args, cwd, timeoutMs = 120_000, task = null) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, {
      cwd, windowsHide: true, stdio: ["ignore", "pipe", "pipe"],
      env: {
        PATH: process.env.PATH || "",
        ...(process.env.SystemRoot ? { SystemRoot: process.env.SystemRoot } : {}),
        ...(process.env.WINDIR ? { WINDIR: process.env.WINDIR } : {}),
        HOME: cwd, GIT_CONFIG_NOSYSTEM: "1", GIT_TERMINAL_PROMPT: "0",
        GIT_OPTIONAL_LOCKS: "0", LC_ALL: "C"
      }
    });
    let stdout = "", stderr = "", settled = false;
    if (task) task.child = child;
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      if (task) task.child = null;
      child.kill("SIGTERM");
      setTimeout(() => child.kill("SIGKILL"), 2000).unref?.();
      reject(new Error(command + " timed out"));
    }, timeoutMs);
    timer.unref?.();
    child.stdout.on("data", (chunk) => { if (stdout.length < 128_000) stdout += chunk.toString().slice(0, 128_000 - stdout.length); });
    child.stderr.on("data", (chunk) => { if (stderr.length < 16_000) stderr += chunk.toString().slice(0, 16_000 - stderr.length); });
    child.once("error", (error) => {
      if (settled) return;
      settled = true; clearTimeout(timer); if (task) task.child = null; reject(error);
    });
    child.once("close", (code) => {
      if (settled) return;
      settled = true; clearTimeout(timer); if (task) task.child = null;
      if (code !== 0) reject(new Error(command + " failed: " + stderr.slice(-3000)));
      else resolve(stdout);
    });
  });
}

function publicTask(task) {
  return {
    id: task.id, repo: task.repo, sha: task.sha, status: task.status,
    createdAt: task.createdAt, startedAt: task.startedAt || null,
    completedAt: task.completedAt || null, error: task.error || null,
    finalResponse: task.finalResponse || "", finishReason: task.finishReason || null,
    eventCount: task.eventCount || 0, lastEvent: task.lastEvent || null,
    supportsInteractiveApprovals: task.supportsInteractiveApprovals === true,
    pendingApprovals: [...task.approvals.values()].filter((item) => item.status === "pending")
      .map(({ id, toolName, reason, createdAt }) => ({ id, toolName, reason, createdAt }))
  };
}

export class DshTaskManager {
  constructor() {
    this.tasks = new Map();
    this.active = false;
    this.cleanupTimer = setInterval(() => this.prune(), 60 * 60 * 1000);
    this.cleanupTimer.unref?.();
    this.prune();
  }

  availability(preflight = inspectDeepSeekHarness()) {
    const home = process.env.GHU_DSH_HOME || "";
    if (process.env.GHU_DSH_ENABLED !== "true") return "DeepSeek Harness está desactivado en el agente PC.";
    if (!supportsDshNode(process.versions.node)) return "DeepSeek Harness requiere Node.js ^24.22.3 o >=26.13.1.";
    if (!preflight.available) return preflight.message;
    if (!path.isAbsolute(home) || !fs.existsSync(home)) {
      return "Configura GHU_DSH_HOME con una carpeta absoluta de DeepSeek Harness ya configurada en el PC.";
    }
    let homeStat;
    try { homeStat = fs.lstatSync(home); } catch {
      return "No se puede acceder a la carpeta indicada por GHU_DSH_HOME.";
    }
    const homeRelative = path.relative(os.homedir(), path.resolve(home));
    if (!homeStat.isDirectory() || homeStat.isSymbolicLink() || !homeRelative ||
        homeRelative === ".." || homeRelative.startsWith(".." + path.sep) || path.isAbsolute(homeRelative)) {
      return "GHU_DSH_HOME debe ser una carpeta dedicada dentro del perfil del usuario, no su carpeta personal completa ni un enlace.";
    }
    return null;
  }

  create(input) {
    const unavailable = this.availability();
    if (unavailable) throw new Error(unavailable);
    if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("Invalid task body.");
    const repo = String(input.repo || "");
    const sha = String(input.sha || "").toLowerCase();
    const prompt = input.prompt;
    if (!REPO_RE.test(repo) || repo.includes("..")) throw new Error("repo must be owner/repository.");
    if (!SHA_RE.test(sha)) throw new Error("sha must be a full 40-character commit SHA.");
    if (typeof prompt !== "string" || !prompt.trim() || prompt.length > 20_000) {
      throw new Error("prompt must contain 1 to 20000 characters.");
    }
    const active = [...this.tasks.values()].filter((task) => ["queued", "preparing", "running"].includes(task.status)).length;
    if (active >= MAX_TASKS) throw new Error("Another DeepSeek task is already active.");
    this.prune();
    const task = {
      id: crypto.randomUUID(), repo, sha, prompt: prompt.trim(),
      status: "queued", createdAt: new Date().toISOString(),
      approvals: new Map(), harness: null, cancelled: false, eventCount: 0
    };
    this.tasks.set(task.id, task);
    this.execute(task).catch((error) => {
      if (!task.cancelled) {
        task.status = "failed";
        task.error = String(error?.message || error).slice(0, 3000);
        task.completedAt = new Date().toISOString();
      }
    });
    return publicTask(task);
  }

  async execute(task) {
    if (this.active) {
      task.status = "failed";
      task.error = "Only one DeepSeek runtime task can execute at a time.";
      task.completedAt = new Date().toISOString();
      return;
    }
    this.active = true;
    const root = path.join(process.env.GHU_AGENT_HOME || path.join(os.homedir(), ".github-universal-agent"), "dsh-tasks");
    const workspace = path.join(root, task.id, "workspace");
    const dshHome = path.resolve(process.env.GHU_DSH_HOME);
    task.workspace = workspace;
    task.status = "preparing";
    try {
      const dshToWorkspace = path.relative(dshHome, workspace);
      const workspaceToDsh = path.relative(workspace, dshHome);
      if ((!dshToWorkspace.startsWith(".." + path.sep) && dshToWorkspace !== ".." && !path.isAbsolute(dshToWorkspace)) ||
          (!workspaceToDsh.startsWith(".." + path.sep) && workspaceToDsh !== ".." && !path.isAbsolute(workspaceToDsh))) {
        throw new Error("DeepSeek Harness home and task workspace must be separate directories.");
      }
      fs.mkdirSync(workspace, { recursive: true, mode: 0o700 });
      await run("git", ["init", "--quiet"], workspace, 120_000, task);
      await run("git", ["-c", "protocol.file.allow=never", "remote", "add", "origin", "https://github.com/" + task.repo + ".git"], workspace, 120_000, task);
      await run("git", ["-c", "protocol.file.allow=never", "fetch", "--depth=1", "--no-recurse-submodules", "origin", task.sha], workspace, 180_000, task);
      await run("git", ["checkout", "--quiet", "--detach", "FETCH_HEAD"], workspace, 120_000, task);
      const actual = (await run("git", ["rev-parse", "HEAD"], workspace)).trim().toLowerCase();
      if (actual !== task.sha) throw new Error("Fetched repository did not match the requested commit SHA.");
      await run("git", ["remote", "remove", "origin"], workspace);
      if (task.cancelled) return;
      task.status = "running";
      task.startedAt = new Date().toISOString();
      const result = await runDeepSeekHarnessTask({
        cwd: workspace, dshHome, prompt: task.prompt,
        onHarness: (harness) => { task.harness = harness; if (task.cancelled) void harness.close(); },
        onNotification: (notification) => {
          task.eventCount += 1;
          task.lastEvent = notification.method;
        },
        onApproval: (request) => this.waitForApproval(task, request)
      });
      if (!task.cancelled) {
        task.finalResponse = result.finalResponse;
        task.supportsInteractiveApprovals = result.supportsInteractiveApprovals === true;
        task.finishReason = result.finishReason;
        task.status = result.finishReason === "error" ? "failed" : "completed";
        if (task.status === "failed") task.error = "DeepSeek Harness reported a failed turn.";
        task.completedAt = new Date().toISOString();
      }
    } finally {
      task.harness = null;
      this.active = false;
    }
  }

  waitForApproval(task, request) {
    if (task.cancelled) return Promise.resolve(false);
    const id = crypto.randomUUID();
    return new Promise((resolve) => {
      const approval = {
        id, toolName: String(request.toolName || "unknown").slice(0, 120),
        reason: String(request.reason || "").slice(0, 1000),
        createdAt: new Date().toISOString(), status: "pending", resolve
      };
      task.approvals.set(id, approval);
      approval.timer = setTimeout(() => {
        if (approval.status !== "pending") return;
        approval.status = "expired";
        resolve(false);
      }, 120_000);
      approval.timer.unref?.();
    });
  }

  decide(taskId, approvalId, approved) {
    const task = this.tasks.get(taskId);
    const approval = task?.approvals.get(approvalId);
    if (!approval || approval.status !== "pending") return null;
    approval.status = approved ? "allowed-once" : "rejected";
    clearTimeout(approval.timer);
    approval.resolve(approved === true);
    return { id: approval.id, status: approval.status };
  }

  async cancel(taskId) {
    const task = this.tasks.get(taskId);
    if (!task) return null;
    if (["completed", "failed", "cancelled"].includes(task.status)) return publicTask(task);
    task.cancelled = true;
    task.status = "cancelled";
    task.completedAt = new Date().toISOString();
    for (const approval of task.approvals.values()) {
      if (approval.status === "pending") {
        approval.status = "cancelled";
        clearTimeout(approval.timer);
        approval.resolve(false);
      }
    }
    if (task.child) task.child.kill("SIGTERM");
    if (task.harness) await task.harness.close().catch(() => {});
    return publicTask(task);
  }

  get(taskId) {
    const task = this.tasks.get(taskId);
    return task ? publicTask(task) : null;
  }

  async publish(taskId) {\n    const task = this.tasks.get(taskId);\n    if (!task) return null;\n    if (task.status !== "completed") throw new Error("Solo se pueden publicar tareas DeepSeek completadas correctamente.");\n    if (task.published) throw new Error("Esta tarea ya fue publicada en GitHub.");\n    if (!task.workspace || !fs.existsSync(task.workspace)) throw new Error("El workspace de DeepSeek ya no está disponible.");\n    const result = await publishDshWorkspace({ repo: task.repo, sha: task.sha, workspace: task.workspace, taskId: task.id });\n    task.published = result;\n    return result;\n  }\n\n  async diff(taskId) {
    const task = this.tasks.get(taskId);
    if (!task?.workspace) return null;
    if (["queued", "preparing", "running"].includes(task.status)) {
      return { diff: "", status: "", newFiles: [], error: "La revisión está disponible cuando la tarea termine o se cancele." };
    }
    try {
      const output = await run("git", ["-c", "diff.external=", "-c", "core.pager=cat", "diff", "--no-ext-diff", "--no-textconv", "--binary", "HEAD"], task.workspace, 30_000);
      const status = await run("git", ["status", "--short", "--untracked-files=normal"], task.workspace, 15_000);
      const names = (await run("git", ["ls-files", "--others", "--exclude-standard", "-z"], task.workspace, 15_000))
        .split("\0").filter(Boolean).slice(0, MAX_NEW_FILES);
      const newFiles = [];
      let remaining = MAX_NEW_FILE_BYTES;
      for (const name of names) {
        const normalized = name.replaceAll("\\\\", "/");
        if (!normalized || normalized.startsWith("/") ||
            normalized.split("/").some((part) => !part || part === "." || part === "..")) continue;
        const target = path.resolve(task.workspace, name);
        const relative = path.relative(task.workspace, target);
        if (!relative || relative.startsWith(".." + path.sep) || path.isAbsolute(relative)) continue;
        let current = task.workspace;
        let safe = true;
        for (const part of relative.split(path.sep)) {
          current = path.join(current, part);
          try {
            if (fs.lstatSync(current).isSymbolicLink()) { safe = false; break; }
          } catch { safe = false; break; }
        }
        if (!safe) continue;
        try {
          const stat = fs.lstatSync(target);
          if (!stat.isFile()) continue;
          const allowed = Math.max(0, Math.min(stat.size, remaining));
          const buffer = Buffer.alloc(allowed);
          const descriptor = fs.openSync(target, "r");
          try { if (allowed > 0) fs.readSync(descriptor, buffer, 0, allowed, 0); }
          finally { fs.closeSync(descriptor); }
          const content = buffer.toString("utf8");
          const isText = Buffer.from(content, "utf8").equals(buffer) && !buffer.includes(0);
          newFiles.push({
            path: normalized,
            size: stat.size,
            content: isText ? content : null,
            binary: !isText,
            truncated: allowed < stat.size
          });
          remaining -= allowed;
        } catch {}
        if (remaining <= 0) break;
      }
      return {
        diff: output.slice(0, MAX_DIFF_CHARS),
        status: status.slice(0, 16_000),
        newFiles
      };
    } catch (error) {
      return { diff: "", status: "", newFiles: [], error: "Unable to produce diff: " + String(error?.message || error) };
    }
  }

  prune() {
    const cutoff = Date.now() - TASK_TTL_MS;
    for (const [id, task] of this.tasks) {
      if (task.completedAt && Date.parse(task.completedAt) < cutoff) {
        this.tasks.delete(id);
        if (task.workspace) {
          try { fs.rmSync(path.dirname(task.workspace), { recursive: true, force: true }); } catch {}
        }
      }
    }
    const root = path.join(
      process.env.GHU_AGENT_HOME || path.join(os.homedir(), ".github-universal-agent"),
      "dsh-tasks"
    );
    if (!fs.existsSync(root)) return;
    for (const name of fs.readdirSync(root)) {
      const taskDirectory = path.join(root, name);
      try {
        const directoryStat = fs.lstatSync(taskDirectory);
        if (!directoryStat.isDirectory() || directoryStat.isSymbolicLink()) continue;
        const workspace = path.join(taskDirectory, "workspace");
        const workspaceStat = fs.existsSync(workspace) ? fs.lstatSync(workspace) : directoryStat;
        if (workspaceStat.isSymbolicLink()) continue;
        if (workspaceStat.mtimeMs < cutoff) {
          fs.rmSync(taskDirectory, { recursive: true, force: true });
        }
      } catch {}
    }
  }
}
