import test from "node:test";
import assert from "node:assert/strict";
import { runDeepSeekHarnessTask } from "../src/dsh-sdk-runner.mjs";

test("DSH task runner rejects relative workspace paths", async () => {
  await assert.rejects(
    runDeepSeekHarnessTask({ cwd: ".", dshHome: "/tmp/dsh-home", prompt: "Inspect this project" }),
    /absolute workspace path/
  );
});

test("DSH task runner rejects relative isolated homes", async () => {
  await assert.rejects(
    runDeepSeekHarnessTask({ cwd: "/tmp/workspace", dshHome: ".", prompt: "Inspect this project" }),
    /absolute isolated directory/
  );
});

test("DSH task runner rejects empty or oversized prompts before loading the SDK", async () => {
  await assert.rejects(
    runDeepSeekHarnessTask({ cwd: "/tmp/workspace", dshHome: "/tmp/dsh-home", prompt: " " }),
    /1 to 20000 characters/
  );
  await assert.rejects(
    runDeepSeekHarnessTask({ cwd: "/tmp/workspace", dshHome: "/tmp/dsh-home", prompt: "x".repeat(20001) }),
    /1 to 20000 characters/
  );
});


test("published DeepSeek SDK dependency exports the expected runner", async () => {
  const sdk = await import("@deepseek-ai/dsh-sdk-client");
  assert.equal(typeof sdk.DeepSeekHarness, "function");
});
