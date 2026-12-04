import { json } from "@remix-run/node";
import { env } from "~/lib/env.server";

export function loader() {
  return json({ product: "Watchtower", requiresHttps: env.SECURE_COOKIES }, {
    headers: { "Cache-Control": "no-store" },
  });
}
