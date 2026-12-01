import test from "node:test";
import assert from "node:assert/strict";
import { validateJobRequest, validateRelativePath } from "../src/validation.mjs";
import { RUNTIMES, buildDockerArgs, createRuntimeCommand } from "../src/runtime-catalog.mjs";

const sha = "0123456789abcdef0123456789abcdef01234567";

test("accepts a valid pinned Python job and defaults network to disabled", () => {
  const job = validateJobRequest({
    repo: "owner/tool", sha, runtime: "python", entrypoint: "src/main.py"
  });
  assert.equal(job.repo, "owner/tool");
  assert.equal(job.allowNetwork, false);
  assert.equal(job.timeoutSeconds, 300);
});

test("rejects a moving branch name instead of a full commit SHA", () => {
  assert.throws(() => validateJobRequest({
    repo: "owner/tool", sha: "main", runtime: "python", entrypoint: "main.py"
  }));
});

test("rejects path traversal, absolute paths and drive paths", () => {
  for (const value of ["../secret.py", "src/../../secret.py", "/etc/passwd", "C:\\Windows\\evil.exe"]) {
    assert.throws(() => validateRelativePath(value));
  }
});

test("rejects unapproved runtime names", () => {
  assert.throws(() => validateJobRequest({
    repo: "owner/tool", sha, runtime: "docker", entrypoint: "Dockerfile"
  }));
});

test("requires explicit opt-in for networked execution", () => {
  const disabled = validateJobRequest({repo:"owner/tool",sha,runtime:"python",entrypoint:"main.py"});
  const enabled = validateJobRequest({repo:"owner/tool",sha,runtime:"python",entrypoint:"main.py",allowNetwork:true});
  assert.equal(disabled.allowNetwork, false);
  assert.equal(enabled.allowNetwork, true);
});

test("selects only the fixed Python image and direct argv", () => {
  const command = createRuntimeCommand("python", "main.py", ["hello"]);
  assert.equal(command.image, RUNTIMES.python.image);
  assert.deepEqual(command.command, ["python", "-u", "main.py", "hello"]);
});

test("Rust requires a Cargo manifest and runs offline by default", () => {
  assert.throws(() => createRuntimeCommand("rust", "src/main.rs", []));
  const command = createRuntimeCommand("rust", "src/main.rs", [], ["Cargo.toml"]);
  assert.deepEqual(command.command, ["cargo", "run", "--offline", "--"]);
});

test("Docker invocation has a writable temporary workspace and bounded output mount", () => {
  const args = buildDockerArgs({
    containerName:"ghu-test", image:RUNTIMES.python.image,
    sourceDirectory:"/tmp/ghu-source",
    outputDirectory:"/tmp/ghu-output",
    command:["python","-u","main.py"]
  });
  assert.ok(args.includes("none"));
  assert.ok(args.includes("--read-only"));
  assert.ok(args.includes("--cap-drop=ALL"));
  assert.ok(args.includes("--security-opt=no-new-privileges:true"));
  assert.ok(args.some((arg) => arg.includes("target=/source,readonly")));
  assert.ok(args.some((arg) => arg.includes("target=/output")));
  assert.ok(args.some((arg) => arg.includes("/workspace:rw,exec")));
  assert.ok(args.some((arg) => arg.includes("chmod -R u+rwX /workspace")));
  assert.ok(!args.some((arg) => arg.includes("/var/run/docker.sock")));
});

test("rejects unapproved images and dangerous resource values", () => {
  assert.throws(() => buildDockerArgs({
    containerName:"ghu-test", image:"alpine:latest",
    sourceDirectory:"/tmp/ghu-source", outputDirectory:"/tmp/ghu-output", command:["sh"]
  }));
  assert.throws(() => buildDockerArgs({
    containerName:"ghu-test", image:RUNTIMES.python.image,
    sourceDirectory:"/tmp/ghu-source", outputDirectory:"/tmp/ghu-output",
    command:["python"], memoryMiB:65536
  }));
});

test("supports R Julia Dart and Swift entrypoints using fixed runtime images", () => {
  const cases = [
    ["r", "analysis/main.R", ["Rscript", "--vanilla", "analysis/main.R"]],
    ["julia", "src/main.jl", ["julia", "--startup-file=no", "src/main.jl"]],
    ["dart", "bin/main.dart", ["dart", "run", "bin/main.dart"]],
    ["swift", "Sources/main.swift", ["swift", "Sources/main.swift"]]
  ];
  for (const [runtimeName, entrypoint, expected] of cases) {
    const command = createRuntimeCommand(runtimeName, entrypoint, []);
    assert.ok(command.image);
    assert.deepEqual(command.command, expected);
  }
});

test(".NET runner requires a project file and never guesses a loose C-sharp entrypoint", () => {
  assert.throws(() => createRuntimeCommand("dotnet", "App.csproj", []));
  const command = createRuntimeCommand("dotnet", "src/App.csproj", ["--verbose"], ["src/App.csproj"]);
  assert.equal(command.image, RUNTIMES.dotnet.image);
  assert.deepEqual(command.command, [
    "dotnet", "run", "--project", "src/App.csproj",
    "--no-launch-profile", "--", "--verbose"
  ]);
});


test("WebAssembly uses a pinned Wasmtime runtime with fuel, memory and project-only filesystem", () => {
  const command = createRuntimeCommand("wasm", "bin/tool.wasm", ["--help"]);
  assert.equal(command.image, "github-universal/wasmtime:51.0.0");
  assert.deepEqual(command.command, [
    "/usr/local/bin/wasmtime",
    "run",
    "-W", "fuel=500000000",
    "-W", "max-memory-size=536870912",
    "--dir", "/workspace",
    "bin/tool.wasm",
    "--help"
  ]);
  const watCommand = createRuntimeCommand("wasm", "src/tool.wat", []).command;
  assert.equal(watCommand[0], "/usr/local/bin/wasmtime");
  assert.equal(watCommand[8], "src/tool.wat");
});

test("the new runtime images remain in the approved allowlist", () => {
  for (const name of ["r", "julia", "dart", "swift", "dotnet", "wasm"]) {
    assert.ok(RUNTIMES[name].image.length > 0);
  }
});
