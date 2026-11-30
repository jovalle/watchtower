import { useEffect } from "react";

let locks = 0;
let unlock: (() => void) | undefined;

/** Pause user scrolling while leaving the document position available to browser history. */
export function usePageScrollLock(active: boolean) {
  useEffect(() => {
    if (!active) return;
    if (locks++ === 0) {
      const root = document.documentElement;
      const width = root.clientWidth;
      const previousOverflow = root.style.overflowY;
      root.style.overflowY = "hidden";

      // WebKit can drop a classic scrollbar gutter even when it is set to stable.
      const gutter = root.clientWidth - width;
      if (gutter > 0) root.style.setProperty("--page-scrollbar-gap", `${gutter}px`);
      unlock = () => {
        root.style.overflowY = previousOverflow;
        if (gutter > 0) root.style.removeProperty("--page-scrollbar-gap");
      };
    }
    return () => {
      if (--locks === 0) {
        unlock?.();
        unlock = undefined;
      }
    };
  }, [active]);
}
