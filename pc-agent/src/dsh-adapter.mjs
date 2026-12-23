import { spawnSync } from "node:child_process";
import os from "node:os";
import path from "node:path";

function parseVersion(value) {
  const match = String(value || "").match(/(?:^|[^0-9])(\d+)\.(\d+)\.(\d+)(?:[-+][0-9A-Za-z.-]+)?/);
  return match ? match.slice(1).map(Number) : null;
}

function atLeast(actual, required) {
  for (let index = 0; index < required.length; index += 1) {
    if (actual[index] > required[index]) return true;
    if (actual[index] < required[index]) return false;
  }
  return true;
}

export function supportsDshNode(version) {
  const actual = parseVersion(version);
  if (!actual) return false;
  return atLeast(actual, [24, 22, 3]) || atLeast(actual, [26, 13, 1]);
}

/**
 * Read-only DSH preflight. It never starts an agent, installs packages,
 * reads provider credentials, or executes repository code.
 */
export function inspectDeepSeekHarness(options = {}) {
  const enabled = options.enabled ?? process.env.GHU_DSH_ENABLED === "true";
  const nodeVersion = options.nodeVersion ?? process.versions.node;
  const dshBin = options.dshBin ?? process.env.GHU_DSH_BIN ?? "dsh";
  const dshHome = options.dshHome ?? process.env.GHU_DSH_HOME ??
    path.join(os.homedir(), ".github-universal-agent", "dsh-home");

  if (!enabled) {
    return {
      id: "deepseek-harness",
      enabled: false,
      available: false,
      state: "disabled",
      message: "DeepSeek Harness está desactivado. Actívalo explícitamente en el PC.",
      requirements: { node: "^24.22.3 || >=26.13.1", cli: "dsh" }
    };
  }

  if (!supportsDshNode(nodeVersion)) {
    return {
      id: "deepseek-harness",
      enabled: true,
      available: false,
      state: "node-version-unsupported",
      message: "DeepSeek Harness requiere Node.js ^24.22.3 o >=26.13.1. El agente PC puede seguir usando sus motores actuales.",
      requirements: { node: "^24.22.3 || >=26.13.1", cli: "dsh" }
    };
  }

  const result = spawnSync(dshBin, ["--version"], {
    encoding: "utf8",
    windowsHide: true,
    timeout: 5000,
    stdio: ["ignore", "pipe", "pipe"]
  });

  if (result.error || result.status !== 0) {
    return {
      id: "deepseek-harness",
      enabled: true,
      available: false,
      state: "cli-not-found",
      message: "No se encontró el ejecutable dsh o no pudo responder a --version.",
      requirements: { node: "^24.22.3 || >=26.13.1", cli: "dsh" }
    };
  }

  const version = String(result.stdout || result.stderr || "").trim().slice(0, 100);
  return {
    id: "deepseek-harness",
    enabled: true,
    available: true,
    state: "ready-for-configuration",
    version,
    dshHome,
    message: "CLI detectado. Falta validar el perfil, proveedor/modelo y permisos antes de habilitar tareas.",
    requirements: { node: "^24.22.3 || >=26.13.1", cli: "dsh" }
  };
}
