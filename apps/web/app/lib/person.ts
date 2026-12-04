export function personHref(source: string, id: string, credit: "actor" | "director" = "actor") {
  const query = new URLSearchParams({ source });
  if (credit === "director") query.set("credit", credit);
  return `/app/actor/${encodeURIComponent(id)}?${query.toString()}`;
}
