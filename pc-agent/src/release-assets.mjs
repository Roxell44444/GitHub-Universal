import path from "node:path";

export function normalizeLinuxArchitecture(value) {
  const normalized = String(value || "").toLowerCase();
  if (["amd64", "x86_64", "x64"].includes(normalized)) return "amd64";
  if (["arm64", "aarch64"].includes(normalized)) return "arm64";
  return null;
}

function releaseAssetKind(name) {
  const lower = String(name || "").toLowerCase();
  if (/\.(tar\.gz|tgz)$/.test(lower)) return "tar-gz";
  if (/\.tar\.xz$/.test(lower)) return "tar-xz";
  if (/\.tar$/.test(lower)) return "tar";
  if (/\.zip$/.test(lower)) return "zip";
  if (/\.bin$/.test(lower) || !path.extname(lower)) return "binary";
  return null;
}

export function selectLinuxReleaseAsset(assets, architecture) {
  const arch = normalizeLinuxArchitecture(architecture);
  if (!arch || !Array.isArray(assets)) return null;
  const candidates = assets
    .filter((asset) => asset && typeof asset.name === "string" &&
      typeof asset.browser_download_url === "string" &&
      Number.isFinite(asset.size) && asset.size > 0 && asset.size <= 128 * 1024 * 1024)
    .map((asset) => {
      const name = asset.name.toLowerCase();
      const kind = releaseAssetKind(name);
      const linux = /(^|[._-])linux([._-]|$)|unknown-linux/.test(name);
      const cpu = arch === "amd64"
        ? /(^|[._-])(amd64|x86_64|x64)([._-]|$)/.test(name)
        : /(^|[._-])(arm64|aarch64)([._-]|$)/.test(name);
      const excluded = /(checksum|checksums|sha256|\.sig$|\.asc$|sbom|source|darwin|macos|windows|\.deb$|\.rpm$|\.appimage$)/.test(name);
      const priority = ({ "tar.gz": 0, "tar-xz": 1, tar: 2, zip: 3, binary: 4 })[kind] ?? 99;
      return { asset, kind, linux, cpu, excluded, priority };
    })
    .filter((item) => item.kind && item.linux && item.cpu && !item.excluded)
    .sort((left, right) => left.priority - right.priority || left.asset.name.localeCompare(right.asset.name));
  return candidates[0] || null;
}

export function createReleaseRuntime(selected, args = []) {
  if (!selected || !selected.asset || !selected.kind || !Array.isArray(args)) {
    throw new Error("A selected Linux release asset and argument list are required.");
  }
  const image = "github-universal/toolbox:0.7.0";
  const archive = "/workspace/.github-universal-release-asset";
  if (selected.kind === "binary") {
    return {
      image,
      command: [archive, ...args],
      setupCommands: [],
      runtimeName: "release",
      entrypoint: "GitHub Release · " + selected.asset.name
    };
  }

  const extract = selected.kind === "zip"
    ? "unzip -q " + archive + " -d /tmp/ghu-release"
    : selected.kind === "tar-gz"
      ? "tar --no-same-owner --no-same-permissions -xzf " + archive + " -C /tmp/ghu-release"
      : selected.kind === "tar-xz"
        ? "tar --no-same-owner --no-same-permissions -xJf " + archive + " -C /tmp/ghu-release"
        : "tar --no-same-owner --no-same-permissions -xf " + archive + " -C /tmp/ghu-release";
  const script = [
    "set -eu",
    "rm -rf /tmp/ghu-release",
    "mkdir -p /tmp/ghu-release",
    extract,
    "candidate=\"$(find /tmp/ghu-release -type f ! -name '*.so*' ! -name '*.dll' ! -name '*.dylib' -print0 | while IFS= read -r -d '' file; do kind=\"$(file -b \"$file\")\"; case \"$kind\" in *executable*|*script*) printf '%s\\n' \"$file\"; break ;; esac; done)\"",
    "if [ -z \"$candidate\" ]; then echo 'No executable file was found in the selected release archive.' >&2; exit 24; fi",
    "chmod u+x \"$candidate\"",
    "exec \"$candidate\" \"$@\"" 
  ].join("\n");
  return {
    image,
    command: ["bash", "-lc", script, "ghu", ...args],
    setupCommands: [],
    runtimeName: "release",
    entrypoint: "GitHub Release · " + selected.asset.name
  };
}
