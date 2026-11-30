import { expect, it, vi } from "vitest";
vi.mock("~/lib/config/server-config.server", () => ({ getServerConfig: () => null, getSessionSecret: () => "synthetic-instance-test-secret" }));
import { loader } from "~/routes/api.v1.instance";

it("advertises Android and Android TV pairing and Watch Together support", async () => {
  const response = await loader({ request: new Request("http://watchtower.test/api/v1/instance"), params: {}, context: {} });
  expect(response.status).toBe(200);
  const instance = await response.json();
  expect(instance.features).toMatchObject({ pairing: true, rooms: true });
  expect(instance.pairing.platforms).toEqual(["android-tv", "android"]);

  process.env.WATCH_TOGETHER = "disabled";
  try {
    const disabled = await loader({ request: new Request("http://watchtower.test/api/v1/instance"), params: {}, context: {} });
    expect((await disabled.json()).features).toMatchObject({ pairing: true, rooms: false });
  } finally {
    delete process.env.WATCH_TOGETHER;
  }
});
