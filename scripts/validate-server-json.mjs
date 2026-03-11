#!/usr/bin/env node

import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";

const defaultServerJsonPath = fileURLToPath(new URL("../server.json", import.meta.url));

export async function loadServerJson(serverJsonPath = defaultServerJsonPath) {
  const raw = await readFile(serverJsonPath, "utf8");
  const parsed = JSON.parse(raw);
  if (!parsed.$schema || typeof parsed.$schema !== "string") {
    throw new Error(`Missing $schema in ${serverJsonPath}`);
  }

  return parsed;
}

export async function validateServerJson(serverJsonPath = defaultServerJsonPath) {
  const serverJson = await loadServerJson(serverJsonPath);
  const tempDir = await mkdtemp(path.join(tmpdir(), "sensact-server-schema-"));
  const schemaPath = path.join(tempDir, "server.schema.json");

  try {
    const response = await fetch(serverJson.$schema);
    if (!response.ok) {
      throw new Error(`Failed to download schema ${serverJson.$schema}: ${response.status} ${response.statusText}`);
    }

    const schemaText = await response.text();
    const schemaDocument = JSON.parse(schemaText);
    const spec = detectAjvSpec(schemaDocument.$schema);

    await writeFile(schemaPath, schemaText, "utf8");

    await runCommand("npx", [
      "-y",
      "-p",
      "ajv-cli",
      "-p",
      "ajv-formats",
      "ajv",
      "validate",
      ...(spec ? [`--spec=${spec}`] : []),
      "--strict=false",
      "-c",
      "ajv-formats",
      "-s",
      schemaPath,
      "-d",
      serverJsonPath,
    ]);
  } finally {
    await rm(tempDir, { recursive: true, force: true });
  }
}

function detectAjvSpec(schemaId) {
  if (typeof schemaId !== "string") {
    return null;
  }

  if (schemaId.includes("draft-07")) {
    return "draft7";
  }

  if (schemaId.includes("2019-09")) {
    return "draft2019";
  }

  if (schemaId.includes("2020-12")) {
    return "draft2020";
  }

  return null;
}

async function runCommand(command, args) {
  await new Promise((resolve, reject) => {
    const child = spawn(command, args, {
      stdio: "inherit",
      env: process.env,
    });

    child.on("error", reject);
    child.on("exit", (code) => {
      if (code === 0) {
        resolve();
        return;
      }

      reject(new Error(`${command} ${args.join(" ")} exited with code ${code}`));
    });
  });
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const serverJsonPath = process.argv[2] ? path.resolve(process.argv[2]) : defaultServerJsonPath;

  validateServerJson(serverJsonPath).catch((error) => {
    console.error(error instanceof Error ? error.message : String(error));
    process.exitCode = 1;
  });
}
