import test from "node:test";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import assert from "node:assert/strict";
import { validateJobRequest, validateRelativePath } from "../src/validation.mjs";
import { RUNTIMES, buildDockerArgs, createRuntimeCommand, detectRuntimeCommand } from "../src/runtime-catalog.mjs";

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
    ["julia", "src/main.jl", ["julia", "--project=.", "--startup-file=no", "src/main.jl"]],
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


test("dependency installation requires explicit network opt-in", () => {
  assert.throws(() => validateJobRequest({
    repo:"owner/tool", sha, runtime:"python", entrypoint:"main.py",
    installDependencies:true
  }));
  const approved = validateJobRequest({
    repo:"owner/tool", sha, runtime:"python", entrypoint:"main.py",
    installDependencies:true, allowNetwork:true
  });
  assert.equal(approved.installDependencies, true);
  assert.equal(approved.allowNetwork, true);
});

test("Python installs wheels only and Node ignores install lifecycle scripts", () => {
  const python = createRuntimeCommand(
    "python", "main.py", [], ["requirements.txt"], { installDependencies:true }
  );
  assert.deepEqual(python.setupCommands[0], [
    "python", "-m", "pip", "install", "--disable-pip-version-check",
    "--only-binary=:all:", "--no-input", "--target", "/tmp/python-packages", "-r", "requirements.txt"
  ]);
  const node = createRuntimeCommand(
    "node", "main.js", [], ["package.json", "package-lock.json"], { installDependencies:true }
  );
  assert.deepEqual(node.setupCommands[0], [
    "npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund"
  ]);
});

test("Go dependencies are fetched through go mod without host-side execution", () => {
  const go = createRuntimeCommand(
    "go", "main.go", [], ["go.mod"], { installDependencies:true }
  );
  assert.deepEqual(go.setupCommands[0], ["go", "mod", "download"]);
});

test("Rust dependencies are fetched into the isolated container before offline execution", () => {
  const rust = createRuntimeCommand(
    "rust", "Cargo.toml", [], ["Cargo.toml"], { installDependencies:true }
  );
  assert.deepEqual(rust.setupCommands, [["cargo", "fetch"]]);
});

test("Docker wrapper runs fixed setup argv before the requested entrypoint", () => {
  const args = buildDockerArgs({
    containerName:"ghu-setup-test",
    image:RUNTIMES.python.image,
    sourceDirectory:"/tmp/ghu-source",
    outputDirectory:"/tmp/ghu-output",
    setupCommands:[["python","-m","pip","install","--only-binary=:all:","-r","requirements.txt"]],
    command:["python","-u","main.py"]
  });
  const wrapper = args[args.indexOf("-c") + 1];
  assert.ok(wrapper.includes("'--only-binary=:all:'"));
  assert.ok(wrapper.indexOf("pip") < wrapper.indexOf('"$@"'));
});

test("the new runtime images remain in the approved allowlist", () => {
  for (const name of ["r", "julia", "dart", "swift", "dotnet", "wasm"]) {
    assert.ok(RUNTIMES[name].image.length > 0);
  }
});


test("automatic mode accepts a repository job without a client-selected runtime", () => {
  const job = validateJobRequest({
    repo:"owner/tool", sha, runtime:"auto", entrypoint:"AUTO"
  });
  assert.equal(job.runtime, "auto");
  assert.equal(job.entrypoint, "AUTO");
});

test("automatic runner detects Go module and Rust project manifests", () => {
  const go = detectRuntimeCommand("/tmp/ghu-empty", ["go.mod", "main.go"]);
  assert.equal(go.runtimeName, "go");
  assert.equal(go.entrypoint, "go.mod");
  assert.deepEqual(go.command, ["go", "run", ".",]);

  const rust = detectRuntimeCommand("/tmp/ghu-empty", ["Cargo.toml", "src/main.rs"]);
  assert.equal(rust.runtimeName, "rust");
  assert.equal(rust.entrypoint, "Cargo.toml");
  assert.deepEqual(rust.command, ["cargo", "run", "--offline", "--"]);
});


test("automatic runner selects npm start from package.json without asking the phone for a file", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-node-"));
  try {
    fs.writeFileSync(path.join(directory, "package.json"), JSON.stringify({
      name: "sample-tool",
      scripts: { start: "node cli.js" }
    }));
    const plan = detectRuntimeCommand(directory, ["package.json", "package-lock.json", "cli.js"]);
    assert.equal(plan.runtimeName, "node");
    assert.equal(plan.entrypoint, "package.json");
    assert.deepEqual(plan.command, ["npm", "start"]);
    assert.deepEqual(plan.setupCommands, []);
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});

test("automatic runner finds Python CLI entrypoints and prepares dependencies only when requested", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-python-entry-"));
  try {
    fs.writeFileSync(path.join(directory, "pyproject.toml"), "[project]\nname='sample'\n");
    fs.writeFileSync(path.join(directory, "requirements.txt"), "requests==2.32.0\n");
    fs.mkdirSync(path.join(directory, "src"), { recursive: true });
    fs.writeFileSync(path.join(directory, "src", "main.py"), "print('ok')\n");
    const plan = detectRuntimeCommand(directory, [
      "pyproject.toml", "requirements.txt", "src/main.py"
    ], [], { installDependencies: true });
    assert.equal(plan.runtimeName, "python");
    assert.equal(plan.entrypoint, "src/main.py");
    assert.deepEqual(plan.setupCommands[0].slice(0, 5), [
      "python", "-m", "pip", "install", "--disable-pip-version-check"
    ]);
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});


test("automatic runner selects Maven and Gradle build systems", () => {
  const maven = detectRuntimeCommand("/tmp/ghu-project", ["pom.xml", "src/main/java/Main.java"]);
  assert.equal(maven.runtimeName, "maven");
  assert.deepEqual(maven.command, ["mvn", "-q", "exec:java"]);

  const gradle = detectRuntimeCommand("/tmp/ghu-project", [
    "settings.gradle.kts", "build.gradle.kts", "gradlew", "src/main/java/Main.java"
  ]);
  assert.equal(gradle.runtimeName, "gradle");
  assert.deepEqual(gradle.command, ["./gradlew", "run", "--no-daemon"]);
});


test("automatic runner detects a Makefile run target in a general Linux toolbox", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-make-"));
  try {
    fs.writeFileSync(path.join(directory, "Makefile"), "all:\n\techo build\nrun:\n\t./tool --version\n");
    const plan = detectRuntimeCommand(directory, ["Makefile"]);
    assert.equal(plan.runtimeName, "toolbox");
    assert.equal(plan.entrypoint, "Makefile");
    assert.deepEqual(plan.command, ["make", "-f", "Makefile", "run"]);
    assert.equal(plan.image, "github-universal/toolbox:0.7.0");
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});

test("automatic runner supports generic run scripts without trying install scripts", () => {
  const plan = detectRuntimeCommand("/tmp/ghu-project", ["README.md", "run.sh", "install.sh"]);
  assert.equal(plan.runtimeName, "toolbox");
  assert.equal(plan.entrypoint, "run.sh");
  assert.deepEqual(plan.command, ["bash", "--noprofile", "--norc", "run.sh"]);
});

test("automatic runner builds and launches a CMake executable in the toolbox", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-cmake-"));
  try {
    fs.writeFileSync(path.join(directory, "CMakeLists.txt"), [
      "cmake_minimum_required(VERSION 3.16)",
      "project(sample)",
      "add_executable(sample src/main.cpp)"
    ].join("\n"));
    const plan = detectRuntimeCommand(directory, ["CMakeLists.txt", "src/main.cpp"], ["--help"]);
    assert.equal(plan.runtimeName, "toolbox");
    assert.equal(plan.entrypoint, "CMakeLists.txt");
    assert.equal(plan.image, "github-universal/toolbox:0.7.0");
    assert.ok(plan.command.join(" ").includes("cmake --build /tmp/ghu-build"));
    assert.ok(plan.command.join(" ").includes("/tmp/ghu-build/'sample'"));
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});

test("C and C++ runners compile with their respective compiler and pass args", () => {
  const c = createRuntimeCommand("cpp", "main.c", ["--version"]);
  const cpp = createRuntimeCommand("cpp", "main.cpp", ["--help"]);
  assert.ok(c.command.join(" ").includes("gcc"));
  assert.ok(cpp.command.join(" ").includes("g++"));
  assert.ok(!c.command.join(" ").includes("g++"));
  assert.deepEqual(c.command.slice(-2), ["ghu", "--version"]);
  assert.deepEqual(cpp.command.slice(-2), ["ghu", "--help"]);
});


test("automatic runner resolves a Python pyproject console script", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-python-"));
  try {
    fs.writeFileSync(path.join(directory, "pyproject.toml"), [
      "[project]",
      'name = "sample-tool"',
      "[project.scripts]",
      'sample-tool = "sample_tool.cli:main"'
    ].join("\n"));
    const plan = detectRuntimeCommand(directory, ["pyproject.toml", "src/sample_tool/cli.py"]);
    assert.equal(plan.runtimeName, "python");
    assert.equal(plan.entrypoint, "pyproject.toml");
    assert.equal(plan.command[0], "python");
    assert.equal(plan.command[1], "-c");
    assert.ok(plan.command[2].includes('importlib.import_module("sample_tool.cli")'));
    assert.ok(plan.command[2].includes('getattr(_value,"main")'));
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});

test("Node runner chooses the matching lockfile package manager", () => {
  const npm = createRuntimeCommand(
    "node", "main.js", [], ["package.json", "package-lock.json"], { installDependencies:true }
  );
  assert.deepEqual(npm.setupCommands[0], [
    "npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund"
  ]);

  const pnpm = createRuntimeCommand(
    "node", "main.js", [], ["package.json", "pnpm-lock.yaml"], { installDependencies:true }
  );
  assert.deepEqual(pnpm.setupCommands[0], [
    "corepack", "pnpm", "install", "--ignore-scripts"
  ]);

  const yarn = createRuntimeCommand(
    "node", "main.js", [], ["package.json", "yarn.lock"], { installDependencies:true }
  );
  assert.deepEqual(yarn.setupCommands[0], [
    "corepack", "yarn", "install", "--ignore-scripts"
  ]);
});

test("Ruby tools run under Bundler when a Gemfile is present", () => {
  const command = createRuntimeCommand(
    "ruby", "bin/tool", [], ["Gemfile"], { installDependencies:true }
  );
  assert.deepEqual(command.command, ["bundle", "exec", "ruby", "bin/tool"]);
  assert.deepEqual(command.setupCommands, [
    ["bundle", "config", "set", "path", "/tmp/bundle"],
    ["bundle", "install", "--jobs", "4", "--retry", "2"]
  ]);
});

test("Python project script dependencies are installed only after network opt-in", () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "ghu-auto-python-deps-"));
  try {
    fs.writeFileSync(path.join(directory, "pyproject.toml"), [
      "[project]",
      'name = "sample-tool"',
      "[project.scripts]",
      'sample-tool = "sample_tool.cli:main"'
    ].join("\n"));
    const plan = detectRuntimeCommand(directory, ["pyproject.toml", "src/sample_tool/cli.py"], [], {
      installDependencies: true
    });
    assert.equal(plan.setupCommands[0][0], "python");
    assert.ok(plan.setupCommands[0].includes("."));
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});
