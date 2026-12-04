import { NavLink, useLocation } from "@remix-run/react";
import { Container, PageHeader, SectionNavigation } from "~/components/layout";
import { buttonStyles } from "~/components/ui";
import { MOOD_PATH, moodFilters, moodHref } from "~/lib/mood";

export default function WatchNavigation() {
  const { pathname, search } = useLocation();
  const type = pathname === "/app/watch/movies" ? "movie"
    : pathname === "/app/watch/series" ? "show"
    : undefined;
  const pickByMood = type
    ? moodHref({ ...moodFilters(new URLSearchParams(search)), type })
    : pathname === MOOD_PATH ? `${MOOD_PATH}${search}` : MOOD_PATH;

  return (
    <Container size="wide" className="pt-8">
      <PageHeader
        title="Watch"
        actions={(
          <NavLink to={pickByMood} end className={({ isActive }) => buttonStyles({
            variant: isActive ? "primary" : "secondary",
            size: "sm",
          })}>
            Pick by Mood
          </NavLink>
        )}
        navigation={<SectionNavigation label="Watch sections" items={[
          { label: "Movies", to: "/app/watch/movies" },
          { label: "Series", to: "/app/watch/series" },
          { label: "New in Library", to: "/app/watch/recent" },
        ]} />}
      />
    </Container>
  );
}
