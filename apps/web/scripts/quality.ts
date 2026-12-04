import { readFileSync } from "node:fs";
import { exportQualityProfile, previewArrProfile, previewSharedProfile } from "../app/lib/quality/migration.server";
import { object, QualityProfileError, readQualityProfile } from "../app/lib/quality/profile";

function readJson(path: string): unknown {
  const content = readFileSync(path, "utf8");
  try { return JSON.parse(content); }
  catch { throw new QualityProfileError(path, "Invalid JSON."); }
}

function previewFile(input: unknown) {
  const source = object(input);
  if (source?.source !== "arr") return { profile: readQualityProfile(input), findings: [] };
  if (typeof source.id !== "string" || typeof source.revision !== "number") {
    throw new QualityProfileError("id, revision", "An Arr preview requires a Watchtower profile ID and revision.");
  }
  const languages = source.languages;
  if (languages !== undefined && !Array.isArray(languages)) {
    throw new QualityProfileError("languages", "Expected a list of Arr language IDs and names.");
  }
  return previewArrProfile(source.profile, source.formats, {
    id: source.id,
    revision: source.revision,
    languages: languages?.map((value, index) => {
      const language = object(value);
      if (typeof language?.id !== "number" || typeof language.name !== "string") {
        throw new QualityProfileError(`languages[${index}]`, "Expected a numeric ID and language name.");
      }
      return { id: language.id, name: language.name };
    }),
  });
}

try {
  const [command, input, shared, ...extra] = process.argv.slice(2);
  if (!input || extra.length || (command !== "preview" && (command !== "export" || shared))) {
    throw new Error("Usage: bun scripts/quality.ts preview <profile-or-arr-bundle.json> [shared-update.json] | export <profile.json>");
  }
  const data = readJson(input);
  if (command === "export") {
    process.stdout.write(exportQualityProfile(readQualityProfile(data)));
  } else {
    const preview = shared ? previewSharedProfile(readQualityProfile(data), readQualityProfile(readJson(shared))) : previewFile(data);
    process.stdout.write(`${JSON.stringify(preview, null, 2)}\n`);
    if (!preview.profile) process.exitCode = 1;
  }
} catch (error) {
  const finding = error instanceof QualityProfileError ? { path: error.path, message: error.message } : { message: error instanceof Error ? error.message : "Could not read the profile." };
  process.stderr.write(`${JSON.stringify(finding)}\n`);
  process.exitCode = 1;
}
