#!/usr/bin/env node
import fs from "fs";
import path from "path";

const root = process.cwd();
const versionPath = path.join(root, "VERSION");
const gradlePath = path.join(root, "app", "build.gradle.kts");
const changelogPath = path.join(root, "CHANGELOG.md");

const current = fs.readFileSync(versionPath, "utf8").trim();
const parts = current.split(".").map(Number);
if (parts.length !== 3 || parts.some(Number.isNaN)) {
  throw new Error(`Invalid VERSION format: ${current}`);
}

const nextVersion = `${parts[0]}.${parts[1]}.${parts[2] + 1}`;
fs.writeFileSync(versionPath, `${nextVersion}\n`);

let gradle = fs.readFileSync(gradlePath, "utf8");
const codeMatch = gradle.match(/versionCode\s*=\s*(\d+)/);
if (codeMatch) {
  const nextCode = Number(codeMatch[1]) + 1;
  gradle = gradle.replace(/versionCode\s*=\s*\d+/, `versionCode = ${nextCode}`);
  fs.writeFileSync(gradlePath, gradle);
}

const date = new Date().toISOString().slice(0, 10);
const entry = `## v${nextVersion} (${date})\n- Patch release\n\n`;
const existingLog = fs.existsSync(changelogPath) ? fs.readFileSync(changelogPath, "utf8") : "# Changelog\n\n";
const updatedLog = existingLog.startsWith("# Changelog")
  ? existingLog.replace(/^# Changelog\s*\n+/, `# Changelog\n\n${entry}`)
  : `# Changelog\n\n${entry}${existingLog}`;
fs.writeFileSync(changelogPath, updatedLog);

console.log(`Bumped TitanCode from v${current} to v${nextVersion}`);
