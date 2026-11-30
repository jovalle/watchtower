import { describe, expect, it } from "vitest";
import { mediaChapters, mediaDetail, mediaMarkers } from "~/lib/native/catalog.server";
import type { PlexMetadata } from "~/lib/plex/types";

describe("native chapters and recap markers", () => {
  const sample: PlexMetadata = {
    ratingKey: "101",
    key: "/library/metadata/101",
    guid: "plex://episode/abc",
    type: "episode",
    title: "Pilot",
    Marker: [
      { type: "recap", startTimeOffset: 0, endTimeOffset: 35_000 },
      { type: "intro", startTimeOffset: 40_000, endTimeOffset: 100_000 },
      { type: "credits", startTimeOffset: 2_500_000, endTimeOffset: 2_600_000, final: true },
      { type: "commercial", startTimeOffset: 500_000, endTimeOffset: 530_000 },
    ],
    Chapter: [
      { id: 1, index: 1, tag: "Cold Open", startTimeOffset: 0, endTimeOffset: 120_000, thumb: "/library/media/1/chapterImages/1" },
      { id: 2, index: 2, startTimeOffset: 120_000, endTimeOffset: 600_000 },
      { id: 3, index: 3, startTimeOffset: 600_000, endTimeOffset: 600_000 },
    ],
  };

  it("extracts intro, recap, and credits markers while filtering unknown types", () => {
    const markers = mediaMarkers(sample);
    expect(markers).toEqual([
      { type: "recap", startMs: 0, endMs: 35_000, final: false },
      { type: "intro", startMs: 40_000, endMs: 100_000, final: false },
      { type: "credits", startMs: 2_500_000, endMs: 2_600_000, final: true },
    ]);
  });

  it("normalizes valid chapters with fallback titles and protected thumbnail URLs", () => {
    const chapters = mediaChapters(sample);
    expect(chapters).toHaveLength(2);
    expect(chapters[0]).toEqual({
      id: "1",
      index: 1,
      title: "Cold Open",
      startMs: 0,
      endMs: 120_000,
      thumbUrl: "/api/v1/images?src=%2Flibrary%2Fmedia%2F1%2FchapterImages%2F1&w=320&h=180",
    });
    expect(chapters[1]).toEqual({
      id: "2",
      index: 2,
      title: "Chapter 2",
      startMs: 120_000,
      endMs: 600_000,
      thumbUrl: null,
    });
  });

  it("includes chapters and markers on mediaDetail", () => {
    const detail = mediaDetail(sample);
    expect(detail.markers).toHaveLength(3);
    expect(detail.chapters).toHaveLength(2);
  });
});
