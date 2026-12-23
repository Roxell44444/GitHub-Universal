import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { DshTaskManager } from "../src/dsh-task-manager.mjs";

test("DeepSeek task manager remains disabled unless explicitly enabled", () => {
  const previous = process.env.GHU_DSH_ENABLED;
  try {
    process.env.GHU_DSH_ENABLED = "false";
    const manager = new DshTaskManager();
    assert.match(manager.availability(), /desactivado/i);
  } finally {
    if (previous === undefined) delete process.env.GHU_DSH_ENABLED;
    else process.env.GHU_DSH_ENABLED = previous;
  }
});

test("DeepSeek task manager does not accept task creation while disabled", () => {
  const previous = process.env.GHU_DSH_ENABLED;
  try {
    process.env.GHU_DSH_ENABLED = "false";
    const manager = new DshTaskManager();
    assert.throws(
      () => manager.create({ repo: "owner/repo", sha: "a".repeat(40), prompt: "Test" }),
      /desactivado/i
    );
  } finally {
    if (previous === undefined) delete process.env.GHU_DSH_ENABLED;
    else process.env.GHU_DSH_ENABLED = previous;
  }
});


test("DeepSeek diff returns bounded previews for new regular files and skips symlinks", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-dsh-review-"));
  const workspace = path.join(root, "workspace");
  fs.mkdirSync(workspace);
  try {
    execFileSync("git", ["init", "--quiet"], { cwd: workspace });
    execFileSync("git", ["config", "user.name", "GitHub Universal Tests"], { cwd: workspace });
    execFileSync("git", ["config", "user.email", "tests@example.invalid"], { cwd: workspace });
    fs.writeFileSync(path.join(workspace, "base.txt"), "baseline\\n");
    execFileSync("git", ["add", "base.txt"], { cwd: workspace });
    execFileSync("git", ["commit", "--quiet", "-m", "baseline"], { cwd: workspace });
    fs.writeFileSync(path.join(workspace, "new.txt"), "new content\\n");
    fs.symlinkSync(path.join(workspace, "base.txt"), path.join(workspace, "link.txt"));

    const manager = new DshTaskManager();
    manager.tasks.set("dsh-review-test", { workspace });
    const review = await manager.diff("dsh-review-test");
    assert.ok(review);
    assert.equal(review.newFiles.some((file) => file.path === "new.txt" && file.content === "new content\\n"), true);
    assert.equal(review.newFiles.some((file) => file.path === "link.txt"), false);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
