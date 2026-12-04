import { beforeEach, expect, it, vi } from "vitest";

const mocks = vi.hoisted(() => ({ owner: vi.fn(), preview: vi.fn() }));
vi.mock("~/lib/operations/owner.server", () => ({
  operationsPrivateHeaders: { "Cache-Control": "private, no-store" },
  requireOperationsOwner: mocks.owner,
}));
vi.mock("~/lib/boxoffice/rules.server", () => ({ previewBoxOfficeRule: mocks.preview }));

import { loader } from "~/routes/app.discover_.boxoffice_.rules";

const request = new Request("https://watchtower.test/app/discover/boxoffice/rules");
const load = () => loader({ request, params: {}, context: {} });

beforeEach(() => vi.resetAllMocks());

it("authorizes the Plex server owner before running the private dry run", async () => {
  const denied = new Response("Forbidden", { status: 403 });
  mocks.owner.mockRejectedValueOnce(denied);
  await expect(load()).rejects.toBe(denied);
  expect(mocks.preview).not.toHaveBeenCalled();
  const server = { adminUserId: 1, machineIdentifier: "fixture-server" };
  const report = { chart: null, rule: null, rows: [], message: "No automatic-add rule is configured." };
  mocks.owner.mockResolvedValue(server);
  mocks.preview.mockResolvedValue(report);
  const response = await load();
  expect(mocks.preview).toHaveBeenCalledExactlyOnceWith(server);
  expect(response.headers.get("Cache-Control")).toBe("private, no-store");
  expect(await response.json()).toEqual(report);
});
