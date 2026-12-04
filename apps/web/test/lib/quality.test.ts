import { describe, expect, it } from "vitest";
import golden from "../fixtures/quality/profile.json";
import { evaluateQuality, readQualityProfile } from "~/lib/quality/profile";
import { exportQualityProfile, previewArrProfile, previewSharedProfile } from "~/lib/quality/migration.server";

const profile = readQualityProfile(golden);

describe("quality profile decisions", () => {
  it("applies quality groups, explains matches, and breaks ties independently of input order", () => {
    const candidates = [
      { id: "b", quality: "web-1080p", codec: ["HEVC"], language: ["English"], hdr: ["HDR10+"] },
      { id: "a", quality: "bluray-1080p", codec: ["hevc"], language: ["English"], hdr: ["HDR10"] },
      { id: "unsupported", quality: "dvd", codec: ["hevc"] },
      { id: "low-score", quality: "web-720p", codec: ["avc"] },
    ];
    const output = evaluateQuality(profile, candidates);
    expect(output).toEqual(evaluateQuality(profile, [...candidates].reverse()));
    expect(output).toMatchObject({
      profile: { id: "balanced", revision: 3, localRevision: null },
      selectedId: "a",
      decisions: [
        { id: "a", accepted: true, tier: 1, score: 8, reason: "eligible", formats: [{ id: "hevc", matched: true }, { id: "english-hdr", matched: true }, { id: "avc", matched: false }] },
        { id: "b", accepted: true, tier: 1, score: 8 },
        { id: "low-score", accepted: false, score: -2, reason: "below_minimum_score" },
        { id: "unsupported", accepted: false, tier: null, reason: "quality_not_allowed" },
      ],
    });
  });

  it("uses separate quality and format cutoffs and rejects downgrades", () => {
    const candidates = [
      { id: "lower", quality: "web-720p", codec: ["hevc"] },
      { id: "same", quality: "bluray-1080p", codec: ["hevc"], hdr: ["hdr10"], language: ["English"] },
      { id: "higher", quality: "web-2160p", codec: ["hevc"] },
    ];
    const output = evaluateQuality(profile, candidates, { id: "current", quality: "web-1080p", codec: ["hevc"] });
    expect(output.selectedId).toBe("same");
    expect(Object.fromEntries(output.decisions.map(({ id, reason }) => [id, reason]))).toEqual({
      same: "format_upgrade", lower: "quality_downgrade", higher: "quality_cutoff_met",
    });
    expect(evaluateQuality(profile, candidates.slice(1, 2), { ...candidates[1], id: "current", codec: [] }).selectedId).toBe("same");
    expect(evaluateQuality(profile, [candidates[2]], { id: "current", quality: "web-720p" }).decisions[0].reason).toBe("quality_upgrade");
  });

  it("keeps unknown values neutral and applies local rule and upgrade overrides", () => {
    const overridden = readQualityProfile({
      ...golden, overrides: { revision: 1, upgrade: { allowed: false }, formats: {
        "no-avc": { id: "no-avc", name: "Known non-AVC codec", score: 5, conditions: [{ field: "codec", values: ["avc"], negate: true }] },
      } },
    });
    const result = evaluateQuality(overridden, [{ id: "unknown", quality: "web-1080p" }, { id: "known", quality: "web-1080p", codec: ["hevc"] }]);
    expect(result.selectedId).toBe("known");
    expect(result.decisions[1].formats.at(-1)).toMatchObject({ score: 0, matched: false, conditions: [{ result: "unknown" }] });
    expect(evaluateQuality(overridden, [{ id: "high", quality: "web-2160p" }], { id: "current", quality: "web-720p" }).decisions[0].reason).toBe("upgrades_disabled");
  });
});

describe("quality migration preview", () => {
  it("round trips native JSON and preserves explicit local overrides on shared updates", () => {
    const current = readQualityProfile({
      ...golden, overrides: { revision: 2, minimumScore: 2, formats: { avc: null, hevc: { ...golden.formats[0], score: 9 } } },
    });
    expect(readQualityProfile(JSON.parse(exportQualityProfile(current)))).toEqual(current);
    const incoming = readQualityProfile({ ...golden, revision: 4, minimumScore: -1, formats: golden.formats.slice(0, 2) });
    const preview = previewSharedProfile(current, incoming);
    expect(preview.profile?.overrides).toEqual(current.overrides);
    expect(preview.changes).toContainEqual({ path: "minimumScore", before: 2, after: 2, localOverride: true });
    expect(previewSharedProfile(current, current)).toMatchObject({ profile: null, findings: [{ path: "revision" }, { path: "overrides" }] });
    expect(evaluateQuality(preview.profile!, [{ id: "local", quality: "web-1080p", codec: ["hevc"] }])).toMatchObject({
      profile: { revision: 4, localRevision: 2 },
      decisions: [{ score: 9 }],
    });
  });

  it("preserves ordered Arr groups and reports unsupported format and size rules", () => {
    const settings = {
      name: "An Arr Profile",
      upgradeAllowed: true, cutoff: 1000, minFormatScore: 0, cutoffFormatScore: 8, minUpgradeFormatScore: 2,
      items: [
        { quality: { id: 5, name: "WEBDL-720p" }, allowed: true },
        { id: 1000, name: "Combined HD", allowed: true, items: [
          { quality: { id: 3, name: "WEBDL-1080p" }, allowed: true, maxSize: 10 },
          { quality: { id: 7, name: "Bluray-1080p" }, allowed: false },
        ] },
      ],
      formatItems: [{ format: 1, score: 4 }, { format: 2, score: -5 }],
    };
    const formats = [
      { id: 1, name: "English", specifications: [{ implementation: "LanguageSpecification", negate: false, fields: [{ name: "value", value: 1 }] }] },
      { id: 2, name: "Release regex", specifications: [{ implementation: "ReleaseTitleSpecification", fields: [{ name: "value", value: ".*" }] }] },
    ];
    const result = previewArrProfile(settings, formats, { id: "arr", revision: 1, languages: [{ id: 1, name: "English" }] });
    expect(result.profile).toBeNull();
    expect(result.findings).toEqual(expect.arrayContaining([
      expect.objectContaining({ path: "items[1].items[0].maxSize", code: "unsupported" }),
      expect.objectContaining({ path: "formatItems[1]", code: "unsupported", message: expect.stringContaining("ReleaseTitleSpecification") }),
    ]));
    delete settings.items[1].items![0].maxSize;
    settings.formatItems.pop();
    const imported = previewArrProfile(settings, formats, { id: "arr", revision: 1, languages: [{ id: 1, name: "English" }] });
    expect(imported.findings).toEqual([]);
    expect(imported.profile).toMatchObject({
      tiers: [["webdl-720p"], ["webdl-1080p", "bluray-1080p"]],
      upgrade: { qualityCutoff: "webdl-1080p", minimumGain: 2 },
      formats: [{ score: 4, conditions: [{ field: "language", values: ["english"] }] }],
    });
  });
});
