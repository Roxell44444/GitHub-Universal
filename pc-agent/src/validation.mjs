import { RUNTIMES } from "./runtime-catalog.mjs";

const REPO_PATTERN = /^[A-Za-z0-9_.-]{1,100}\/[A-Za-z0-9_.-]{1,100}$/;
const SHA_PATTERN = /^[a-fA-F0-9]{40}$/;
const RUNTIME_NAMES = new Set([...Object.keys(RUNTIMES), "auto"]);

export function validateJobRequest(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    throw new Error("Request must be a JSON object");
  }
  const repo = typeof input.repo === "string" ? input.repo.trim() : "";
  if (!REPO_PATTERN.test(repo) || repo.split("/").some((part) => part === "." || part === "..")) {
    throw new Error("repo must be owner/repository using safe characters");
  }
  const sha = typeof input.sha === "string" ? input.sha.trim() : "";
  if (!SHA_PATTERN.test(sha)) throw new Error("sha must be a full 40-character commit SHA");

  const runtime = typeof input.runtime === "string" ? input.runtime.toLowerCase() : "";
  if (!RUNTIME_NAMES.has(runtime)) throw new Error("Unsupported runtime: " + runtime);
  const entrypoint = runtime === "auto"
    ? (input.entrypoint === "AUTO" ? "AUTO" : validateRelativePath(input.entrypoint))
    : validateRelativePath(input.entrypoint);

  const args = input.args === undefined ? [] : input.args;
  if (!Array.isArray(args) || args.length > 20 ||
      args.some((arg) => typeof arg !== "string" || arg.length > 1024 || arg.includes("\0"))) {
    throw new Error("args must be an array of at most 20 short strings");
  }
  const timeoutSeconds = input.timeoutSeconds === undefined ? 300 : input.timeoutSeconds;
  const memoryMiB = input.memoryMiB === undefined ? 1024 : input.memoryMiB;
  const cpus = input.cpus === undefined ? 1 : input.cpus;
  const allowNetwork = input.allowNetwork === undefined ? false : input.allowNetwork;
  const installDependencies = input.installDependencies === undefined ? false : input.installDependencies;

  if (typeof installDependencies !== "boolean") {
    throw new Error("installDependencies must be a boolean");
  }
  if (installDependencies && !allowNetwork) {
    throw new Error("installDependencies requires allowNetwork=true and explicit user consent");
  }
  if (!Number.isInteger(timeoutSeconds) || timeoutSeconds < 10 || timeoutSeconds > 900) {
    throw new Error("timeoutSeconds must be an integer between 10 and 900");
  }
  if (!Number.isInteger(memoryMiB) || memoryMiB < 128 || memoryMiB > 4096) {
    throw new Error("memoryMiB must be an integer between 128 and 4096");
  }
  if (typeof cpus !== "number" || !Number.isFinite(cpus) || cpus < 0.25 || cpus > 4) {
    throw new Error("cpus must be between 0.25 and 4");
  }
  if (typeof allowNetwork !== "boolean") throw new Error("allowNetwork must be a boolean");

  return Object.freeze({
    repo,
    sha: sha.toLowerCase(),
    runtime,
    entrypoint,
    args: [...args],
    timeoutSeconds,
    memoryMiB,
    cpus,
    allowNetwork,
    installDependencies
  });
}

export function validateRelativePath(value) {
  if (typeof value !== "string") throw new Error("entrypoint must be a string");
  const normalized = value.replaceAll("\\", "/");
  if (
    normalized.length === 0 ||
    normalized.length > 240 ||
    normalized.startsWith("/") ||
    /^[a-zA-Z]:/.test(normalized) ||
    normalized.includes("\0") ||
    normalized.split("/").some((part) => part === "" || part === "." || part === "..")
  ) {
    throw new Error("entrypoint must be a safe relative path without traversal");
  }
  return normalized;
}
