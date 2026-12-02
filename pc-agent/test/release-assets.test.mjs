import test from "node:test";
import assert from "node:assert/strict";
import {
  normalizeLinuxArchitecture,
  selectLinuxReleaseAsset,
  createReleaseRuntime
} from "../src/release-assets.mjs";

const asset = (name, size = 1024) => ({
  name,
  size,
  browser_download_url: "https://github.com/example/tool/releases/download/v1/" + name,
  digest: null
});

test("normalizes Docker Linux x86 and ARM architectures", () => {
  assert.equal(normalizeLinuxArchitecture("x86_64"), "amd64");
  assert.equal(normalizeLinuxArchitecture("aarch64"), "arm64");
  assert.equal(normalizeLinuxArchitecture("armv7"), null);
});

test("selects only the matching Linux release asset and ignores Windows/macOS/checksum files", () => {
  const selected = selectLinuxReleaseAsset([
    asset("tool_1.0_windows_amd64.zip"),
    asset("tool_1.0_darwin_arm64.tar.gz"),
    asset("tool_1.0_linux_arm64.tar.gz"),
    asset("tool_1.0_linux_amd64.sha256"),
    asset("tool_1.0_linux_amd64.tar.gz")
  ], "amd64");
  assert.equal(selected.asset.name, "tool_1.0_linux_amd64.tar.gz");
  assert.equal(selected.kind, "tar-gz");

  const arm = selectLinuxReleaseAsset([
    asset("tool_linux_amd64.tar.gz"),
    asset("tool_linux_aarch64.tar.xz")
  ], "arm64");
  assert.equal(arm.asset.name, "tool_linux_aarch64.tar.xz");
  assert.equal(arm.kind, "tar-xz");
});

test("rejects unknown architectures, unsupported packages and oversized release assets", () => {
  assert.equal(selectLinuxReleaseAsset([asset("tool_linux_amd64.tar.gz")], "armv7"), null);
  assert.equal(selectLinuxReleaseAsset([asset("tool_linux_amd64.rar")], "amd64"), null);
  assert.equal(selectLinuxReleaseAsset([asset("tool_linux_amd64.tar.gz", 200 * 1024 * 1024)], "amd64"), null);
});

test("creates a safely argument-separated command for a raw Linux release binary", () => {
  const selected = selectLinuxReleaseAsset([asset("tool_linux_amd64")], "amd64");
  const runtime = createReleaseRuntime(selected, ["--help", "value with spaces"]);
  assert.equal(runtime.runtimeName, "release");
  assert.deepEqual(runtime.command, [
    "/workspace/.github-universal-release-asset", "--help", "value with spaces"
  ]);
});

test("extracts tar release assets inside the toolbox container before executing", () => {
  const selected = selectLinuxReleaseAsset([asset("tool_linux_amd64.tar.gz")], "amd64");
  const runtime = createReleaseRuntime(selected, ["--version"]);
  assert.equal(runtime.image, "github-universal/toolbox:0.7.0");
  const script = runtime.command[2];
  assert.ok(script.includes("tar --no-same-owner --no-same-permissions -xzf"));
  assert.ok(script.includes("find /tmp/ghu-release -type f"));
  assert.ok(script.includes("file -b"));
  assert.ok(script.includes("chmod u+x"));
  assert.deepEqual(runtime.command.slice(-2), ["ghu", "--version"]);
});

test("selects and extracts ZIP release packages without assuming executable permission bits", () => {
  const selected = selectLinuxReleaseAsset([asset("tool_linux_amd64.zip")], "amd64");
  assert.equal(selected.kind, "zip");
  const runtime = createReleaseRuntime(selected, ["--help"]);
  const script = runtime.command[2];
  assert.ok(script.includes("unzip -q"));
  assert.ok(script.includes("file -b"));
  assert.ok(script.includes("chmod u+x"));
  assert.deepEqual(runtime.command.slice(-2), ["ghu", "--help"]);
});
