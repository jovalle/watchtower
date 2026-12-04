import { Bookmark, Compass, Film, House, Tv } from "lucide-react";

export const desktopNavigation = "(min-width: 1024px)";

const primary = [
  { label: "Home", to: "/app", icon: House, deepLink: /^\/app\/?$/ },
  { label: "Series", to: "/app/watch/series", icon: Tv, deepLink: /^\/app\/media\/(show|season|episode)\/\d+\/?$/ },
  { label: "Movies", to: "/app/watch/movies", icon: Film, deepLink: /^\/app\/media\/movie\/\d+\/?$/ },
  { label: "Watchlist", to: "/app/stuff/watchlist", icon: Bookmark, deepLink: /^\/app\/watchlist\/?$/ },
  { label: "Discover", to: "/app/discover", icon: Compass, deepLink: /^\/app\/media\/(movie|show)\/(tmdb|imdb)-/ },
];

export function primaryNavigation(pathname: string, discoveryDisabled: boolean) {
  return primary.filter(({ to }) => !discoveryDisabled || to !== "/app/discover").map((item) => ({
    ...item,
    current: item.deepLink.test(pathname) ||
      (item.to !== "/app" && (pathname === item.to || pathname.startsWith(item.to + "/"))),
  }));
}
