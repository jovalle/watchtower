import { PassThrough } from "node:stream";
import { describe, expect, it } from "vitest";
import { createBodyClosingTransform } from "~/entry.server";

async function runTransform(chunks: string[]): Promise<string> {
  const input = new PassThrough();
  const output = input.pipe(createBodyClosingTransform());
  const collected: string[] = [];
  output.on("data", (chunk: Buffer | string) => {
    collected.push(typeof chunk === "string" ? chunk : chunk.toString("utf8"));
  });
  const done = new Promise<string>((resolve, reject) => {
    output.on("end", () => resolve(collected.join("")));
    output.on("error", reject);
  });
  for (const chunk of chunks) {
    input.write(chunk);
  }
  input.end();
  return done;
}

describe("createBodyClosingTransform", () => {
  it("keeps Remix single-fetch streaming markers inside <body> so Safari/Cloudflare never render a stray $", async () => {
    const result = await runTransform([
      '<!DOCTYPE html><html><body><main>Hello</main></body></html><!--$?--><template id="B:0"></template><!--/$-->',
      '<div hidden id="S:0"><script>window.__remixContext.streamController.close();</script></div><script>$RC("B:0","S:0")</script>',
    ]);

    expect(result).toBe(
      '<!DOCTYPE html><html><body><main>Hello</main><!--$?--><template id="B:0"></template><!--/$-->' +
        '<div hidden id="S:0"><script>window.__remixContext.streamController.close();</script></div><script>$RC("B:0","S:0")</script></body></html>',
    );
    expect(result.endsWith("</body></html>")).toBe(true);
  });

  it("handles </body></html> split across stream chunk boundaries", async () => {
    const result = await runTransform([
      "<html><body><p>Hi</p></bo",
      'dy></html><!--$--><script>ok()</script><!--/$-->',
    ]);

    expect(result).toBe('<html><body><p>Hi</p><!--$--><script>ok()</script><!--/$--></body></html>');
  });

  it("passes non-HTML payloads through unchanged", async () => {
    const result = await runTransform(["plain text without closing tags"]);
    expect(result).toBe("plain text without closing tags");
  });
});
