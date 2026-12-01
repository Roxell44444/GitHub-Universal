import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { collectChangedArtifacts, hashSourceTree, resolveArtifactFile, validateOutputPath } from "../src/artifacts.mjs";

function tempDirectory() { return fs.mkdtempSync(path.join(os.tmpdir(), "ghu-artifacts-")); }
function write(root, relative, contents) {
  const destination = path.join(root, ...relative.split("/"));
  fs.mkdirSync(path.dirname(destination), { recursive: true });
  fs.writeFileSync(destination, contents);
  return destination;
}

test("validates safe output-relative paths and rejects traversal", () => {
  assert.equal(validateOutputPath("reports/result.csv"), "reports/result.csv");
  for (const value of ["../secret", "/etc/passwd", "C:\\Windows\\x", "a//b", "a/../b"]) {
    assert.throws(() => validateOutputPath(value));
  }
});

test("returns only new or changed files and ignores symlinks", () => {
  const root = tempDirectory();
  const source = path.join(root, "source");
  const output = path.join(root, "output");
  fs.mkdirSync(source); fs.mkdirSync(output);
  write(source, "input.txt", "original");
  write(output, "input.txt", "original");
  write(output, "result.txt", "generated");
  write(output, "report/summary.csv", "a,b\n1,2\n");
  const outside = write(root, "outside.txt", "do not expose");
  fs.symlinkSync(outside, path.join(output, "leak.txt"));
  const result = collectChangedArtifacts(source, output, hashSourceTree(source).hashes);
  assert.deepEqual(result.artifacts.map((item) => item.path).sort(), ["report/summary.csv", "result.txt"]);
  assert.equal(fs.existsSync(path.join(output, "input.txt")), false);
  assert.equal(fs.lstatSync(path.join(output, "leak.txt")).isSymbolicLink(), true);
  fs.rmSync(root, { recursive: true, force: true });
});

test("download resolution verifies manifest path and SHA-256", () => {
  const root = tempDirectory();
  const source = path.join(root, "source");
  const output = path.join(root, "output");
  fs.mkdirSync(source); fs.mkdirSync(output);
  write(output, "result.txt", "ok");
  const collected = collectChangedArtifacts(source, output, hashSourceTree(source).hashes);
  const resolved = resolveArtifactFile(output, "result.txt", collected.artifacts);
  assert.equal(fs.readFileSync(resolved.path, "utf8"), "ok");
  assert.throws(() => resolveArtifactFile(output, "../outside.txt", collected.artifacts));
  fs.writeFileSync(resolved.path, "tampered");
  assert.throws(() => resolveArtifactFile(output, "result.txt", collected.artifacts));
  fs.rmSync(root, { recursive: true, force: true });
});


test("dependency caches and generated build folders are never published as artifacts", () => {
  const root = tempDirectory();
  const source = path.join(root, "source");
  const output = path.join(root, "output");
  fs.mkdirSync(source); fs.mkdirSync(output);
  write(output, "node_modules/pkg/index.js", "dependency");
  write(output, "target/debug/app", "binary");
  write(output, "reports/result.csv", "actual output");
  const collected = collectChangedArtifacts(source, output, hashSourceTree(source).hashes);
  assert.deepEqual(collected.artifacts.map((item) => item.path), ["reports/result.csv"]);
  fs.rmSync(root, { recursive: true, force: true });
});

test("truncates output after the configured file limit", () => {
  const root = tempDirectory();
  const source = path.join(root, "source");
  const output = path.join(root, "output");
  fs.mkdirSync(source); fs.mkdirSync(output);
  for (let i = 0; i < 4; i += 1) write(output, "file-" + i + ".txt", "x");
  const result = collectChangedArtifacts(source, output, hashSourceTree(source).hashes, { maxFiles: 2 });
  assert.equal(result.artifacts.length, 2);
  assert.equal(result.truncated, true);
  fs.rmSync(root, { recursive: true, force: true });
});
