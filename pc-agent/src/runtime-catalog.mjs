export const RUNTIMES = Object.freeze({
  python: {
    label: "Python",
    image: "python:3.12-slim",
    command(entrypoint, args) { return ["python", "-u", entrypoint, ...args]; }
  },
  node: {
    label: "Node.js",
    image: "node:22-bookworm-slim",
    command(entrypoint, args) { return ["node", entrypoint, ...args]; }
  },
  java: {
    label: "Java",
    image: "eclipse-temurin:21-jdk",
    command(entrypoint, args) {
      return entrypoint.toLowerCase().endsWith(".jar")
        ? ["java", "-jar", entrypoint, ...args]
        : ["java", entrypoint, ...args];
    }
  },
  go: {
    label: "Go",
    image: "golang:1.24-bookworm",
    command(entrypoint, args) { return ["go", "run", entrypoint, ...args]; }
  },
  rust: {
    label: "Rust / Cargo",
    image: "rust:1.86-slim",
    command(_entrypoint, args) { return ["cargo", "run", "--offline", "--", ...args]; },
    requiresManifest: "Cargo.toml"
  },
  php: {
    label: "PHP",
    image: "php:8.4-cli",
    command(entrypoint, args) { return ["php", entrypoint, ...args]; }
  },
  ruby: {
    label: "Ruby",
    image: "ruby:3.4-slim",
    command(entrypoint, args) { return ["ruby", entrypoint, ...args]; }
  },
  perl: {
    label: "Perl",
    image: "perl:5.40-slim",
    command(entrypoint, args) { return ["perl", entrypoint, ...args]; }
  },
  lua: {
    label: "Lua",
    image: "lua:5.4",
    command(entrypoint, args) { return ["lua", entrypoint, ...args]; }
  },
  shell: {
    label: "Shell / Bash",
    image: "bash:5.2",
    command(entrypoint, args) { return ["bash", "--noprofile", "--norc", entrypoint, ...args]; }
  },
  cpp: {
    label: "C / C++",
    image: "gcc:14-bookworm",
    command(entrypoint, args) {
      if (args.length > 0) throw new Error("La compilación C/C++ inicial no acepta argumentos de programa todavía.");
      return ["bash", "-lc", 'g++ "$1" -o /tmp/ghu-program && exec /tmp/ghu-program', "ghu", entrypoint];
    }
  },
  r: {
    label: "R",
    image: "r-base:4.6.2",
    command(entrypoint, args) { return ["Rscript", "--vanilla", entrypoint, ...args]; }
  },
  julia: {
    label: "Julia",
    image: "julia:1.13.4-bookworm",
    command(entrypoint, args) { return ["julia", "--startup-file=no", entrypoint, ...args]; }
  },
  dart: {
    label: "Dart",
    image: "dart:3.14.1-sdk",
    command(entrypoint, args) { return ["dart", "run", entrypoint, ...args]; }
  },
  swift: {
    label: "Swift",
    image: "swift:6.4.3-bookworm-slim",
    command(entrypoint, args) { return ["swift", entrypoint, ...args]; }
  },
  dotnet: {
    label: ".NET",
    image: "mcr.microsoft.com/dotnet/sdk:10.0",
    requiresManifest: ".csproj",
    command(entrypoint, args) {
      return ["dotnet", "run", "--project", entrypoint, "--no-launch-profile", "--", ...args];
    }
  },
  wasm: {
    label: "WebAssembly / WASI",
    image: "github-universal/wasmtime:51.0.0",
    command(entrypoint, args) {
      return [
        "/usr/local/bin/wasmtime",
        "run",
        "-W", "fuel=500000000",
        "-W", "max-memory-size=536870912",
        "--dir", "/workspace",
        entrypoint,
        ...args
      ];
    }
  }
});

const EXTENSIONS = Object.freeze({
  python: [".py"],
  node: [".js", ".mjs", ".cjs"],
  java: [".java", ".jar"],
  go: [".go"],
  rust: [".rs"],
  php: [".php"],
  ruby: [".rb"],
  perl: [".pl"],
  lua: [".lua"],
  shell: [".sh", ".bash"],
  cpp: [".c", ".cc", ".cpp", ".cxx"],
  r: [".r"],
  julia: [".jl"],
  dart: [".dart"],
  swift: [".swift"],
  dotnet: [".csproj"],
  wasm: [".wasm", ".wat"]
});

export function createRuntimeCommand(
  runtimeName,
  entrypoint,
  args,
  manifestNames = [],
  options = {}
) {
  const installDependencies = options.installDependencies === true;
  const runtime = RUNTIMES[runtimeName];
  if (!runtime) throw new Error("Runtime not supported: " + runtimeName);
  const lowerEntry = entrypoint.toLowerCase();
  if (!EXTENSIONS[runtimeName].some((extension) => lowerEntry.endsWith(extension))) {
    throw new Error("Entrypoint extension is incompatible with " + runtimeName);
  }
  if (runtime.requiresManifest) {
    const required = runtime.requiresManifest.toLowerCase();
    const hasManifest = manifestNames.some((name) => {
      const value = String(name).toLowerCase();
      return required.startsWith(".") ? value.endsWith(required) : value === required;
    });
    if (!hasManifest) throw new Error(runtimeName + " execution requires " + runtime.requiresManifest);
  }
  return { image: runtime.image, command: runtime.command(entrypoint, args) };
}

export function buildDockerArgs({
  containerName,
  image,
  sourceDirectory,
  outputDirectory,
  command,
  setupCommands = [],
  memoryMiB = 1024,
  cpus = 1,
  allowNetwork = false
}) {
  if (!/^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,62}$/.test(containerName)) throw new Error("Invalid container name");
  if (!Object.values(RUNTIMES).some((runtime) => runtime.image === image)) throw new Error("Container image is not on the approved runtime list");
  if (!Array.isArray(command) || command.length === 0 ||
      command.some((part) => typeof part !== "string" || part.length > 4096 || part.includes("\0"))) {
    throw new Error("Invalid container command");
  }
  if (!Number.isInteger(memoryMiB) || memoryMiB < 128 || memoryMiB > 4096) throw new Error("memoryMiB must be between 128 and 4096");
  if (typeof cpus !== "number" || !Number.isFinite(cpus) || cpus < 0.25 || cpus > 4) throw new Error("cpus must be between 0.25 and 4");
  if (typeof sourceDirectory !== "string" || sourceDirectory.length === 0) throw new Error("Missing source directory");
  if (typeof outputDirectory !== "string" || outputDirectory.length === 0) throw new Error("Missing output directory");

  const dollar = "$";
  const quote = String.fromCharCode(34);
  const exportCommand =
    "find /workspace -type f -exec sh -c 'for file do " +
    "rel=" + dollar + "{file#/workspace/}; " +
    "target=" + quote + "/output/" + dollar + "rel" + quote + "; " +
    "mkdir -p " + quote + "$(dirname " + quote + dollar + "target" + quote + ")" + quote + "; " +
    "cp -- " + quote + dollar + "file" + quote + " " + quote + dollar + "target" + quote + "; " +
    "done' sh {} +";
  if (!Array.isArray(setupCommands) || setupCommands.some((argv) =>
    !Array.isArray(argv) || argv.length === 0 ||
    argv.some((part) => typeof part !== "string" || part.length > 4096 || part.includes("\0"))
  )) {
    throw new Error("Invalid dependency preparation command");
  }
  const shellQuote = (value) => "'" + value.replaceAll("'", "'\\''") + "'";
  const setupLines = setupCommands.map((argv) => argv.map(shellQuote).join(" "));
  const wrapper = [
    "set -eu",
    "cp -R /source/. /workspace/",
    "chmod -R u+rwX /workspace",
    "cd /workspace",
    ...setupLines,
    "set +e",
    '"$@"',
    "status=$?",
    "set -e",
    exportCommand,
    'exit "$status"'
  ].join("\n");

  return [
    "run", "--rm", "--init", "--name", containerName,
    "--network", allowNetwork ? "bridge" : "none",
    "--read-only",
    "--cap-drop=ALL",
    "--security-opt=no-new-privileges:true",
    "--pids-limit=128",
    "--memory=" + memoryMiB + "m",
    "--cpus=" + String(cpus),
    "--ulimit=nofile=1024:1024",
    "--tmpfs", "/tmp:rw,nosuid,nodev,size=128m",
    "--tmpfs", "/workspace:rw,exec,nosuid,nodev,size=512m,uid=65534,gid=65534,mode=0700",
    "--mount", "type=bind,source=" + sourceDirectory + ",target=/source,readonly",
    "--mount", "type=bind,source=" + outputDirectory + ",target=/output",
    "--workdir=/workspace",
    "--user=65534:65534",
    "--env=HOME=/tmp",
    "--env=TMPDIR=/tmp",
    "--env=PYTHONDONTWRITEBYTECODE=1",
    "--env=PYTHONUNBUFFERED=1",
    "--env=PYTHONPATH=/tmp/python-packages",
    "--env=GOCACHE=/tmp/go-cache",
    "--env=GOPATH=/tmp/go",
    "--env=CARGO_HOME=/tmp/cargo",
    "--entrypoint=/bin/sh",
    image,
    "-c", wrapper, "ghu",
    ...command
  ];
}
