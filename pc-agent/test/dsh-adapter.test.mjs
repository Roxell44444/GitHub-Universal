import test from "node:test";
import assert from "node:assert/strict";
import { inspectDeepSeekHarness, supportsDshNode } from "../src/dsh-adapter.mjs";

test("DSH requires the documented Node.js release line", () => {
  assert.equal(supportsDshNode("24.22.3"), true);
  assert.equal(supportsDshNode("24.23.0"), true);
  assert.equal(supportsDshNode("26.13.1"), true);
  assert.equal(supportsDshNode("22.20.0"), false);
  assert.equal(supportsDshNode("24.22.2"), false);
  assert.equal(supportsDshNode("not-a-version"), false);
});

test("DSH stays disabled unless explicitly enabled", () => {
  const status = inspectDeepSeekHarness({ enabled: false, nodeVersion: "26.13.1" });
  assert.equal(status.enabled, false);
  assert.equal(status.available, false);
  assert.equal(status.state, "disabled");
});

test("unsupported Node version fails preflight without invoking a binary", () => {
  const status = inspectDeepSeekHarness({
    enabled: true,
    nodeVersion: "20.20.0",
    dshBin: "this-command-must-not-be-run"
  });
  assert.equal(status.state, "node-version-unsupported");
  assert.equal(status.available, false);
});

test("missing DSH binary is reported as unavailable", () => {
  const status = inspectDeepSeekHarness({
    enabled: true,
    nodeVersion: "26.13.1",
    dshBin: "ghu-command-that-does-not-exist"
  });
  assert.equal(status.state, "cli-not-found");
  assert.equal(status.available, false);
});
