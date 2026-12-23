import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { publishDshWorkspace } from "../src/dsh-github-publisher.mjs";

const sha = "a".repeat(40);
const taskId = "12345678-1234-4234-8234-123456789abc";

function blobSha(text) {
  const bytes = Buffer.from(text);
  return crypto.createHash("sha1").update(Buffer.from("blob " + bytes.length + "\0")).update(bytes).digest("hex");
}

function response(data, ok = true, status = 200) {
  return { ok, status, text: async () => JSON.stringify(data) };
}

test("publisher creates a new branch with modified, added and deleted regular files", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-dsh-publish-"));
  const workspace = path.join(root, "workspace");
  fs.mkdirSync(workspace);
  fs.writeFileSync(path.join(workspace, "changed.txt"), "updated");
  fs.writeFileSync(path.join(workspace, "new.txt"), "new");
  const calls = [];
  const fetchImpl = async (url, options = {}) => {
    calls.push({ url, options });
    if (url.endsWith("/repos/acme/demo")) return response({ private: false });
    if (url.endsWith("/git/commits/" + sha)) return response({ tree: { sha: "b".repeat(40) } });
    if (url.includes("/git/trees/" + "b".repeat(40))) {
      return response({ truncated: false, tree: [
        { path: "changed.txt", type: "blob", sha: blobSha("old") },
        { path: "deleted.txt", type: "blob", sha: blobSha("gone") }
      ] });
    }
    if (url.endsWith("/git/blobs")) return response({ sha: "c".repeat(40) });
    if (url.endsWith("/git/trees")) return response({ sha: "d".repeat(40) });
    if (url.endsWith("/git/commits")) return response({ sha: "e".repeat(40) });
    if (url.endsWith("/git/refs")) return response({ ref: "refs/heads/dsh/task-12345678" }, true, 201);
    throw new Error("Unexpected API URL: " + url);
  };
  try {
    const result = await publishDshWorkspace({
      repo: "acme/demo", sha, workspace, taskId, token: "ghp_" + "x".repeat(40), fetchImpl
    });
    assert.equal(result.branch, "dsh/task-12345678");
    assert.equal(result.changedFiles, 3);
    assert.equal(result.uploadedFiles, 2);
    const treeCall = calls.find((call) => call.url.endsWith("/git/trees"));
    const entries = JSON.parse(treeCall.options.body).tree;
    assert.equal(entries.some((entry) => entry.path === "deleted.txt" && entry.sha === null), true);
    assert.equal(entries.some((entry) => entry.path === "changed.txt"), true);
    assert.equal(entries.some((entry) => entry.path === "new.txt"), true);
    assert.equal(calls.at(-1).url.endsWith("/git/refs"), true);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("publisher refuses secret-like paths and symlinks", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-dsh-publish-safe-"));
  const workspace = path.join(root, "workspace");
  fs.mkdirSync(workspace);
  try {
    fs.writeFileSync(path.join(workspace, ".env"), "SECRET=1");
    await assert.rejects(
      publishDshWorkspace({ repo: "acme/demo", sha, workspace, taskId, token: "ghp_" + "x".repeat(40), fetchImpl: async () => response({}) }),
      /ruta no permitida/
    );
    fs.rmSync(path.join(workspace, ".env"));
    fs.writeFileSync(path.join(workspace, "plain.txt"), "safe");
    fs.symlinkSync(path.join(workspace, "plain.txt"), path.join(workspace, "link.txt"));
    await assert.rejects(
      publishDshWorkspace({ repo: "acme/demo", sha, workspace, taskId, token: "ghp_" + "x".repeat(40), fetchImpl: async () => response({}) }),
      /enlaces simbólicos/
    );
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("publisher requires a GitHub token", async () => {
  await assert.rejects(
    publishDshWorkspace({ repo: "acme/demo", sha, workspace: os.tmpdir(), taskId, token: "" }),
    /GHU_GITHUB_TOKEN/
  );
});
