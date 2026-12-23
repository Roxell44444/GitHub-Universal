import path from "node:path";

/**
 * Runs one DSH turn inside a caller-created disposable workspace.
 * The caller is responsible for creating that workspace from a pinned commit
 * and for retaining/reviewing its diff. Approval defaults to deny.
 */
export async function runDeepSeekHarnessTask(options = {}) {
  const cwd = options.cwd;
  const dshHome = options.dshHome;
  const prompt = options.prompt;

  if (typeof cwd !== "string" || !path.isAbsolute(cwd)) {
    throw new Error("DeepSeek task cwd must be an absolute workspace path.");
  }
  if (typeof dshHome !== "string" || !path.isAbsolute(dshHome)) {
    throw new Error("DeepSeek task dshHome must be an absolute isolated directory.");
  }
  if (typeof prompt !== "string" || !prompt.trim() || prompt.length > 20_000) {
    throw new Error("DeepSeek task prompt must contain 1 to 20000 characters.");
  }

  const { DeepSeekHarness } = await import("@deepseek-ai/dsh-sdk-client");
  const env = {};
  env.HOME = cwd;
  env.USERPROFILE = cwd;
  env.DSH_HOME = dshHome;
  env.DSH_PERMISSION_MODE = "workspace-write";
  for (const name of ["PATH", "SystemRoot", "WINDIR", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL"]) {
    if (process.env[name]) env[name] = process.env[name];
  }

  const harness = new DeepSeekHarness({
    launch: {
      command: options.dshBin || process.env.GHU_DSH_BIN || "dsh",
      args: ["--profile", "sdk"]
    },
    cwd,
    dshHome,
    env,
    approvalRequests: true,
    initializeTimeoutMs: 15_000,
    requestTimeoutMs: options.timeoutMs ?? 1_800_000,
    shutdownTimeoutMs: 2_000
  });

  try {
    options.onHarness?.(harness);
    harness.client.start();
    const supportsInteractiveApprovals = typeof harness.client.onRequest === "function";
    if (supportsInteractiveApprovals) {
      harness.client.onRequest(async (method, params) => {
        if (method !== "approval/request" || typeof options.onApproval !== "function") {
          return { outcome: "rejected" };
        }
        try {
          const approved = await options.onApproval({
            toolName: String(params?.toolName || "unknown"),
            reason: typeof params?.reason === "string" ? params.reason : "",
            sessionId: typeof params?.sessionId === "string" ? params.sessionId : ""
          });
          return { outcome: approved === true ? "allowed-once" : "rejected" };
        } catch {
          return { outcome: "rejected" };
        }
      });
    }
    await harness.start();
    const result = await harness.run(prompt, {
      onNotification: typeof options.onNotification === "function"
        ? options.onNotification
        : undefined
    });
    return {
      sessionId: result.sessionId,
      finalResponse: String(result.finalResponse || "").slice(0, 64_000),
      finishReason: result.finishReason || null,
      eventCount: Array.isArray(result.events) ? result.events.length : 0,
      notificationCount: Array.isArray(result.notifications) ? result.notifications.length : 0,
      supportsInteractiveApprovals: typeof harness.client.onRequest === "function"
    };
  } finally {
    await harness.close();
  }
}
