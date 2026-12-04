import { Outlet } from "@remix-run/react";
import { Container, PageHeader, SectionNavigation } from "~/components/layout";

export default function MyStuff() {
  return <>
    <Container size="wide" className="pt-8">
      <PageHeader title="My Stuff" navigation={<SectionNavigation label="My Stuff Sections" items={[
        { label: "Watchlist", to: "/app/stuff/watchlist" },
        { label: "Lists", to: "/app/stuff/lists" },
        { label: "Viewing Stats", to: "/app/stuff/stats" },
      ]} />} />
    </Container>
    <Outlet />
  </>;
}
