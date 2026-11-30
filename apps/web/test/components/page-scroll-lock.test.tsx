import { cleanup, render } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { usePageScrollLock } from "~/hooks/usePageScrollLock";
afterEach(() => { cleanup(); vi.restoreAllMocks(); document.documentElement.style.removeProperty("overflow-y"); });
function Overlay({ active }: { active: boolean }) { usePageScrollLock(active); return null; }
it("freezes the document until the last overlay closes without resetting history scroll", () => {
  const root = document.documentElement;
  root.style.overflowY = "auto";
  const scroll = vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  const { rerender } = render(<><Overlay active /><Overlay active /></>);
  expect(root.style.overflowY).toBe("hidden");
  expect(document.body.style.position).toBe("");

  rerender(<><Overlay active={false} /><Overlay active /></>);
  expect(root.style.overflowY).toBe("hidden");

  rerender(<><Overlay active={false} /><Overlay active={false} /></>);
  expect(root.style.overflowY).toBe("auto");
  expect(scroll).not.toHaveBeenCalled();
});
