import fs from "node:fs";
import path from "node:path";

function shellQuote(value) {
  return "'" + String(value).replaceAll("'", "'\\''") + "'";
}

export const RUNTIMES = Object.freeze({
  python: {
    label: "Python",
    image: "python:3.12-slim",
    command(entrypoint, args) { return ["python", "-u", entrypoint, ...args]; }
  },
  node: {
    label: "Node.js",
    image: "node:22-bookworm-slim",
    command(entrypoint, args) {
      if (entrypoint.toLowerCase().endsWith("package.json")) return ["npm", "start", ...(args.length ? ["--", ...args] : [])];
      if (/\.(ts|mts|cts)$/i.test(entrypoint)) return ["node", "--experimental-strip-types", entrypoint, ...args];
      return ["node", entrypoint, ...args];
    }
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
  maven: {
    label: "Java / Maven",
    image: "maven:3.9-eclipse-temurin-21",
    command(_entrypoint, args) { return ["mvn", "-q", "exec:java", ...args]; }
  },
  gradle: {
    label: "Java / Gradle",
    image: "gradle:8.14-jdk21",
    command(entrypoint, args) {
      const wrapper = entrypoint.toLowerCase().endsWith("gradlew");
      return wrapper
        ? ["./gradlew", "run", "--no-daemon", ...args]
        : ["gradle", "run", "--no-daemon", ...args];
    }
  },
  go: {
    label: "Go",
    image: "golang:1.24-bookworm",
    command(entrypoint, args) {
      return entrypoint.toLowerCase().endsWith("go.mod")
        ? ["go", "run", ".", ...args]
        : ["go", "run", entrypoint, ...args];
    }
  },
  rust: {
    label: "Rust / Cargo",
    image: "rust:1.86-slim",
    command(_entrypoint, args) { return ["cargo", "run", "--offline", "--", ...args]; },
    requiresManifest: "Cargo.toml"
  },
  php: {
    label: "PHP",
    image: "composer:2",
    command(entrypoint, args) { return ["php", entrypoint, ...args]; }
  },
  ruby: {
    label: "Ruby",
    image: "ruby:3.4-slim",
    command(entrypoint, args) {
      return ["bundle", "exec", "ruby", entrypoint, ...args];
    }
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
      const compiler = entrypoint.toLowerCase().endsWith(".c") ? "gcc" : "g++";
      const compile = compiler + " " + shellQuote(entrypoint) + " -O2 -o /tmp/ghu-program && exec /tmp/ghu-program";
      return ["bash", "-lc", compile + ' "$@"', "ghu", ...args];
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
    command(entrypoint, args) { return ["julia", "--project=.", "--startup-file=no", entrypoint, ...args]; }
  },
  dart: {
    label: "Dart",
    image: "dart:3.14.1-sdk",
    command(entrypoint, args) { return ["dart", "run", entrypoint, ...args]; }
  },
  swift: {
    label: "Swift",
    image: "swift:6.4.3-bookworm-slim",
    command(entrypoint, args) {
      return entrypoint.toLowerCase().endsWith("package.swift")
        ? ["swift", "run", ...args]
        : ["swift", entrypoint, ...args];
    }
  },
  dotnet: {
    label: ".NET",
    image: "mcr.microsoft.com/dotnet/sdk:10.0",
    requiresManifest: ".csproj",
    command(entrypoint, args) {
      return ["dotnet", "run", "--project", entrypoint, "--no-launch-profile", "--", ...args];
    }
  },
  toolbox: {
    label: "Linux toolchain / Make / CMake",
    image: "github-universal/toolbox:0.7.0",
    command(entrypoint, args) {
      const name = entrypoint.toLowerCase();
      if (name === "makefile") return ["make", ...args];
      if (name === "cmakelists.txt") return ["bash", "-lc", "cmake -S . -B /tmp/ghu-build && cmake --build /tmp/ghu-build --parallel 2", "ghu", ...args];
      if (name === "meson.build") return ["bash", "-lc", "meson setup /tmp/ghu-build . && meson compile -C /tmp/ghu-build", "ghu", ...args];
      return ["bash", "--noprofile", "--norc", entrypoint, ...args];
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
  node: [".js", ".mjs", ".cjs", ".ts", ".mts", ".cts", "package.json"],
  java: [".java", ".jar"],
  maven: ["pom.xml"],
  gradle: ["build.gradle", "build.gradle.kts", "gradlew"],
  go: [".go", "go.mod"],
  rust: [".rs", "cargo.toml"],
  php: [".php"],
  ruby: [".rb"],
  perl: [".pl"],
  lua: [".lua"],
  shell: [".sh", ".bash"],
  cpp: [".c", ".cc", ".cpp", ".cxx"],
  r: [".r"],
  julia: [".jl"],
  dart: [".dart"],
  swift: [".swift", "package.swift"],
  dotnet: [".csproj"],
  toolbox: ["Makefile", "makefile", "run.sh", "start.sh", "cli.sh", "CMakeLists.txt", "meson.build"],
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
  const hasKnownExtension = EXTENSIONS[runtimeName].some((extension) => lowerEntry.endsWith(extension));
  const rubyParts = lowerEntry.split("/");
  const isRubyBinEntrypoint = runtimeName === "ruby" &&
    rubyParts.length >= 2 &&
    rubyParts[rubyParts.length - 2] === "bin" &&
    /^[a-z0-9_.-]+$/.test(rubyParts[rubyParts.length - 1]);
  if (!hasKnownExtension && !isRubyBinEntrypoint) {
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
  const setupCommands = [];
  if (installDependencies) {
    const has = (name) => manifestNames.some((item) => String(item).toLowerCase() === name.toLowerCase());
    switch (runtimeName) {
      case "python":
        if (has("requirements.txt")) {
          setupCommands.push(["python", "-m", "pip", "install", "--disable-pip-version-check", "--only-binary=:all:", "--no-input", "--target", "/tmp/python-packages", "-r", "requirements.txt"]);
        } else if (has("pyproject.toml") || has("setup.py")) {
          setupCommands.push(["python", "-m", "pip", "install", "--disable-pip-version-check", "--no-input", "--target", "/tmp/python-packages", "."]);
        } else throw new Error("Python dependency preparation requires requirements.txt, pyproject.toml or setup.py.");
        break;
      case "node":
        if (!has("package.json")) throw new Error("Node dependency preparation requires package.json.");
        if (has("pnpm-lock.yaml")) {
          setupCommands.push(["corepack", "pnpm", "install", "--ignore-scripts"]);
        } else if (has("yarn.lock")) {
          setupCommands.push(["corepack", "yarn", "install", "--ignore-scripts"]);
        } else {
          setupCommands.push(has("package-lock.json") || has("npm-shrinkwrap.json")
            ? ["npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund"]
            : ["npm", "install", "--ignore-scripts", "--no-audit", "--no-fund"]);
        }
        break;
      case "go":
        if (!has("go.mod")) throw new Error("Go dependency preparation requires go.mod.");
        setupCommands.push(["go", "mod", "download"]);
        break;
      case "rust":
        if (!has("Cargo.toml")) throw new Error("Rust dependency preparation requires Cargo.toml.");
        setupCommands.push(["cargo", "fetch"]);
        break;
      case "ruby":
        if (!has("Gemfile")) throw new Error("Ruby dependency preparation requires Gemfile.");
        setupCommands.push(["bundle", "config", "set", "path", "/tmp/bundle"]);
        setupCommands.push(["bundle", "install", "--jobs", "4", "--retry", "2"]);
        break;
      case "dart":
        if (!has("pubspec.yaml")) throw new Error("Dart dependency preparation requires pubspec.yaml.");
        setupCommands.push(["dart", "pub", "get"]);
        break;
      case "swift":
        if (!has("Package.swift")) throw new Error("Swift dependency preparation requires Package.swift.");
        setupCommands.push(["swift", "package", "resolve"]);
        break;
      case "dotnet":
        setupCommands.push(["dotnet", "restore", entrypoint]);
        break;
      case "julia":
        if (!has("Project.toml")) throw new Error("Julia dependency preparation requires Project.toml.");
        setupCommands.push(["julia", "--project=.", "-e", "using Pkg; Pkg.instantiate()"]);
        break;
      case "php":
        if (!has("composer.json")) throw new Error("PHP dependency preparation requires composer.json.");
        setupCommands.push(["composer", "install", "--no-interaction", "--no-progress", "--no-scripts"]);
        break;
      case "maven":
        if (!has("pom.xml")) throw new Error("Maven dependency preparation requires pom.xml.");
        setupCommands.push(["mvn", "-q", "dependency:go-offline"]);
        break;
      case "gradle":
        if (!has("build.gradle") && !has("build.gradle.kts")) throw new Error("Gradle dependency preparation requires a build.gradle file.");
        setupCommands.push(has("gradlew")
          ? ["./gradlew", "--no-daemon", "dependencies"]
          : ["gradle", "--no-daemon", "dependencies"]);
        break;
      case "toolbox":
        throw new Error("The general Linux toolbox does not install repository-declared dependencies automatically. Use the project's reviewed run target or disable automatic dependency installation.");
        
      default:
        throw new Error("Automatic dependency preparation is not configured for " + runtimeName + ".");
    }
  }
  return { image: runtime.image, command: runtime.command(entrypoint, args), setupCommands };
}

export function detectRuntimeCommand(sourceDirectory, trackedPaths, args = [], options = {}) {
  const files = [...new Set(trackedPaths
    .filter((value) => typeof value === "string" && value.length > 0 && !value.startsWith("/") &&
      !value.split("/").some((part) => part === ".."))
    .map((value) => value.replaceAll("\\", "/")))];
  const lower = files.map((value) => value.toLowerCase());
  const has = (name) => lower.includes(name.toLowerCase());
  const choose = (preferred, predicate) => {
    for (const name of preferred) {
      const found = files.find((value) => value.toLowerCase() === name.toLowerCase());
      if (found) return found;
    }
    return files.filter(predicate).sort((a, b) =>
      a.split("/").length - b.split("/").length || a.localeCompare(b)
    )[0] || null;
  };
  const manifests = [...new Set(files.map((value) => value.split("/").pop()))];

  if (has("package.json")) {
    let manifest = {};
    try { manifest = JSON.parse(fs.readFileSync(path.join(sourceDirectory, "package.json"), "utf8")); } catch {}
    const hasStart = typeof manifest.scripts?.start === "string" && manifest.scripts.start.trim().length > 0;
    const binValue = typeof manifest.bin === "string" ? manifest.bin :
      (manifest.bin && typeof manifest.bin === "object" ? Object.values(manifest.bin).find((value) => typeof value === "string") : null);
    const entry = hasStart ? "package.json" :
      (typeof binValue === "string" ? binValue :
        (typeof manifest.main === "string" ? manifest.main :
          choose(["index.js", "server.js", "main.js", "index.mjs", "main.mjs", "src/index.js", "src/main.js"],
            (value) => /\.(js|mjs|cjs|ts|mts|cts)$/i.test(value))));
    if (entry) return { ...createRuntimeCommand("node", entry, args, manifests, options), runtimeName: "node", entrypoint: entry };
  }
  if (has("requirements.txt") || has("pyproject.toml") || has("setup.py")) {
    if (has("pyproject.toml")) {
      const pyproject = fs.readFileSync(path.join(sourceDirectory, "pyproject.toml"), "utf8");
      const pyprojectLines = pyproject.split(/\r?\n/);
      const sectionStart = pyprojectLines.findIndex((line) => /^\s*\[project\.scripts\]\s*(?:#.*)?$/.test(line));
      const scriptsSection = [];
      if (sectionStart >= 0) {
        for (let index = sectionStart + 1; index < pyprojectLines.length; index += 1) {
          if (/^\s*\[[^\]]+\]\s*$/.test(pyprojectLines[index])) break;
          scriptsSection.push(pyprojectLines[index]);
        }
      }
      for (const line of scriptsSection) {
        const script = line.match(/^\s*(?:"([^"]+)"|'([^']+)'|([A-Za-z0-9_.-]+))\s*=\s*["']([A-Za-z_][A-Za-z0-9_.]*(?:\.[A-Za-z_][A-Za-z0-9_.]*)*):([A-Za-z_][A-Za-z0-9_.]*(?:\.[A-Za-z_][A-Za-z0-9_.]*)*)["']\s*(?:#.*)?$/);
        if (!script) continue;
        const moduleName = script[4];
        const callable = script[5];
        if (!/^[A-Za-z_][A-Za-z0-9_.]*$/.test(moduleName) ||
            !/^[A-Za-z_][A-Za-z0-9_.]*$/.test(callable)) continue;
        const callChain = callable.split(".").map((part) =>
          "_value=getattr(_value," + JSON.stringify(part) + ")").join(";");
        const pythonCode = "import importlib,sys; _value=importlib.import_module(" +
          JSON.stringify(moduleName) + "); " + callChain + "; sys.exit(_value())";
        const command = ["python", "-c", pythonCode, ...args];
        const runtime = createRuntimeCommand("python", "src/main.py", args, manifests, options);
        return { ...runtime, command, runtimeName: "python", entrypoint: "pyproject.toml" };
      }
    }
    const packageMain = choose(["src/__main__.py", "__main__.py", "main.py", "app.py", "src/main.py", "src/app.py", "app/main.py"], (value) => /\.py$/i.test(value));
    if (packageMain) return { ...createRuntimeCommand("python", packageMain, args, manifests, options), runtimeName: "python", entrypoint: packageMain };
  }
  if (has("go.mod")) return { ...createRuntimeCommand("go", "go.mod", args, manifests, options), runtimeName: "go", entrypoint: "go.mod" };
  if (has("Cargo.toml")) return { ...createRuntimeCommand("rust", "Cargo.toml", args, manifests, options), runtimeName: "rust", entrypoint: "Cargo.toml" };
  const projectFile = files.find((value) => /\.csproj$/i.test(value));
  if (projectFile) return { ...createRuntimeCommand("dotnet", projectFile, args, manifests, options), runtimeName: "dotnet", entrypoint: projectFile };
  if (has("Gemfile")) {
    const entry = choose(["main.rb", "app.rb", "bin/main"], (value) => /\.rb$/i.test(value));
    if (entry) return { ...createRuntimeCommand("ruby", entry, args, manifests, options), runtimeName: "ruby", entrypoint: entry };
  }
  if (has("pubspec.yaml")) {
    const entry = choose(["bin/main.dart", "lib/main.dart", "main.dart"], (value) => /\.dart$/i.test(value));
    if (entry) return { ...createRuntimeCommand("dart", entry, args, manifests, options), runtimeName: "dart", entrypoint: entry };
  }
  if (has("pom.xml")) return { ...createRuntimeCommand("maven", "pom.xml", args, manifests, options), runtimeName: "maven", entrypoint: "pom.xml" };
  if (has("gradlew") || has("build.gradle") || has("build.gradle.kts")) {
    const gradleEntry = has("gradlew") ? "gradlew" : (has("build.gradle.kts") ? "build.gradle.kts" : "build.gradle");
    return { ...createRuntimeCommand("gradle", gradleEntry, args, manifests, options), runtimeName: "gradle", entrypoint: gradleEntry };
  }
  if (has("Package.swift")) return { ...createRuntimeCommand("swift", "Package.swift", args, manifests, options), runtimeName: "swift", entrypoint: "Package.swift" };
  if (has("Project.toml")) {
    const entry = choose(["main.jl", "src/main.jl"], (value) => /\.jl$/i.test(value));
    if (entry) return { ...createRuntimeCommand("julia", entry, args, manifests, options), runtimeName: "julia", entrypoint: entry };
  }
  const wasm = choose([], (value) => /\.(wasm|wat)$/i.test(value));
  if (wasm) return { ...createRuntimeCommand("wasm", wasm, args, manifests, options), runtimeName: "wasm", entrypoint: wasm };

  const makefile = choose(["Makefile", "makefile"], (value) => /(^|\/)makefile$/i.test(value));
  if (makefile) {
    const makeText = fs.readFileSync(path.join(sourceDirectory, makefile), "utf8");
    const hasRunTarget = /^run[ \t]*:/m.test(makeText);
    const command = ["make", "-f", makefile, ...(hasRunTarget ? ["run"] : []), ...args];
    return { image: RUNTIMES.toolbox.image, command, setupCommands: [], runtimeName: "toolbox", entrypoint: makefile };
  }

  const cmakeFile = choose(["CMakeLists.txt"], (value) => value.toLowerCase().endsWith("/cmakelists.txt"));
  if (cmakeFile) {
    const cmakeText = fs.readFileSync(path.join(sourceDirectory, cmakeFile), "utf8");
    const target = cmakeText.match(/add_executable\s*\(\s*([A-Za-z0-9_.+-]+)/i)?.[1];
    const commandText = target
      ? "cmake -S " + shellQuote(path.dirname(cmakeFile) || ".") +
        " -B /tmp/ghu-build && cmake --build /tmp/ghu-build --parallel 2 && exec /tmp/ghu-build/" +
        shellQuote(target) + ' "$@"'
      : "cmake -S " + shellQuote(path.dirname(cmakeFile) || ".") +
        " -B /tmp/ghu-build && cmake --build /tmp/ghu-build --parallel 2";
    return {
      image: RUNTIMES.toolbox.image,
      command: ["bash", "-lc", commandText, "ghu", ...args],
      setupCommands: [],
      runtimeName: "toolbox",
      entrypoint: cmakeFile
    };
  }

  const mesonFile = choose(["meson.build"], (value) => value.toLowerCase().endsWith("/meson.build"));
  if (mesonFile) {
    const mesonText = fs.readFileSync(path.join(sourceDirectory, mesonFile), "utf8");
    const target = mesonText.match(/executable\s*\(\s*['"]([^'"]+)['"]/i)?.[1];
    const commandText = "meson setup /tmp/ghu-build " + shellQuote(path.dirname(mesonFile) || ".") +
      " && meson compile -C /tmp/ghu-build" +
      (target ? " && exec /tmp/ghu-build/" + shellQuote(target) + ' "$@"' : "");
    return {
      image: RUNTIMES.toolbox.image,
      command: ["bash", "-lc", commandText, "ghu", ...args],
      setupCommands: [],
      runtimeName: "toolbox",
      entrypoint: mesonFile
    };
  }

  const runScript = choose(["run.sh", "start.sh", "cli.sh"], (value) =>
    /(^|\/)(run|start|cli)\.sh$/i.test(value)
  );
  if (runScript) {
    return { ...createRuntimeCommand("toolbox", runScript, args, manifests, options), runtimeName: "toolbox", entrypoint: runScript };
  }

  const candidates = [
    ["python", ["main.py", "app.py", "__main__.py"], /\.py$/i],
    ["node", ["index.js", "server.js", "main.js", "index.mjs", "main.mjs"], /\.(js|mjs|cjs|ts|mts|cts)$/i],
    ["go", ["main.go"], /\.go$/i],
    ["php", ["index.php", "main.php"], /\.php$/i],
    ["ruby", ["main.rb"], /\.rb$/i],
    ["perl", ["main.pl"], /\.pl$/i],
    ["lua", ["main.lua"], /\.lua$/i],
    ["shell", ["run.sh", "start.sh", "main.sh"], /\.(sh|bash)$/i],
    ["cpp", ["main.cpp", "main.cc", "main.c"], /\.(c|cc|cpp|cxx)$/i],
    ["r", ["main.r", "main.R"], /\.r$/i],
    ["julia", ["main.jl"], /\.jl$/i],
    ["dart", ["main.dart"], /\.dart$/i],
    ["swift", ["main.swift"], /\.swift$/i],
    ["java", ["main.java"], /\.java$/i]
  ];
  for (const [runtimeName, preferred, predicate] of candidates) {
    const entry = choose(preferred, predicate);
    if (entry) return { ...createRuntimeCommand(runtimeName, entry, args, manifests, options), runtimeName, entrypoint: entry };
  }
  throw new Error("No se encontró un inicio automático conocido. El repositorio se descargó, pero necesita una entrada o adaptador específico.");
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
    "--env=PYTHONPATH=/workspace:/workspace/src:/tmp/python-packages",
    "--env=GOCACHE=/tmp/go-cache",
    "--env=GOPATH=/tmp/go",
    "--env=CARGO_HOME=/tmp/cargo",
    "--env=BUNDLE_PATH=/tmp/bundle",
    "--env=NUGET_PACKAGES=/tmp/nuget-packages",
    "--entrypoint=/bin/sh",
    image,
    "-c", wrapper, "ghu",
    ...command
  ];
}
