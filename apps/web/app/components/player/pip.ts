type DocumentPictureInPicture = {
  requestWindow(options: { width: number; height: number; disallowReturnToOpener: boolean }): Promise<Window>;
};

export function documentPictureInPicture() {
  return (window as Window & { documentPictureInPicture?: DocumentPictureInPicture }).documentPictureInPicture;
}

export async function openFloatingPlayer(
  api: DocumentPictureInPicture,
  video: HTMLVideoElement,
  onClose: (returnToPlayer: boolean) => void,
) {
  const parent = video.parentElement;
  const popup = await api.requestWindow({ width: 480, height: 314, disallowReturnToOpener: true });
  if (!parent?.isConnected) {
    popup.close();
    return;
  }

  const { document: doc } = popup;
  doc.title = document.title || "Watchtower";
  const style = doc.createElement("style");
  style.textContent = `
    :root { color-scheme: dark; }
    body { margin: 0; height: 100dvh; display: grid; grid-template-rows: 44px minmax(0, 1fr); background: #0a0a0a; }
    button { justify-self: end; padding: 0 16px; border: 0; color: white; background: transparent; font: 500 14px system-ui; cursor: pointer; }
    button:hover { background: #262626; }
    button:focus-visible { outline: 2px solid #ffb800; outline-offset: -4px; }
    video { width: 100%; height: 100%; background: black; }
  `;
  doc.head.append(style);
  const button = doc.createElement("button");
  button.textContent = "Return to Player";
  const previousControls = video.controls;
  const previousControlsList = video.getAttribute("controlslist");
  const previouslyDisabled = video.hasAttribute("disablepictureinpicture");
  video.controls = true;
  video.setAttribute("controlslist", "nofullscreen nodownload");
  video.setAttribute("disablepictureinpicture", "");
  doc.body.append(button, video);

  let closed = false;
  const restore = (returnToPlayer: boolean) => {
    if (closed) return;
    closed = true;
    video.controls = previousControls;
    if (previousControlsList === null) video.removeAttribute("controlslist");
    else video.setAttribute("controlslist", previousControlsList);
    video.toggleAttribute("disablepictureinpicture", previouslyDisabled);
    if (parent.isConnected) {
      parent.prepend(video);
      onClose(returnToPlayer);
    }
  };

  const close = (returnToPlayer: boolean) => {
    restore(returnToPlayer);
    popup.close();
  };
  popup.addEventListener("pagehide", () => restore(false), { once: true });
  button.addEventListener("click", () => {
    window.focus();
    close(true);
  });
  return close;
}
