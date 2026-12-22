import test from "node:test";
import assert from "node:assert/strict";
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
