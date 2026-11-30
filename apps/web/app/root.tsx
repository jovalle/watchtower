import {
  isRouteErrorResponse,
  Links,
  Meta,
  Outlet,
  Scripts,
  ScrollRestoration,
  useRouteError,
  useRouteLoaderData,
} from "@remix-run/react";
import type { LinksFunction, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";

import "./tailwind.css";
import { Shell } from "~/components/layout";
import { buttonStyles } from "~/components/ui/Button";
import { InstallPrompt } from "~/components/pwa";
import { BrandProvider, getBrandConfig } from "~/lib/brand";
import { runStartupChecks } from "~/lib/startup.server";

function isOfficialReleaseBuild(): boolean {
  return (
    process.env.NODE_ENV === "production" &&
    process.env.WATCHTOWER_RELEASE_CHANNEL === "official"
  );
}

export const meta: MetaFunction<typeof loader> = ({ data }) => {
  const brand = getBrandConfig(Boolean(data?.isOfficialRelease));
  return [
    { title: brand.name },
    { name: "description", content: "Your personal streaming experience" },
  ];
};

export async function loader() {
  // Run startup checks on first request
  await runStartupChecks();
  return json({ isOfficialRelease: isOfficialReleaseBuild() });
}

export const links: LinksFunction = () => [
  { rel: "manifest", href: "/manifest.json" },
  { rel: "preconnect", href: "https://fonts.googleapis.com" },
  {
    rel: "preconnect",
    href: "https://fonts.gstatic.com",
    crossOrigin: "anonymous",
  },
  {
    rel: "stylesheet",
    href: "https://fonts.googleapis.com/css2?family=Inter:ital,opsz,wght@0,14..32,100..900;1,14..32,100..900&family=Playfair+Display:wght@700;900&display=swap",
  },
];

export function Layout({ children }: { children: React.ReactNode }) {
  const rootData = useRouteLoaderData<typeof loader>("root");
  const brand = getBrandConfig(Boolean(rootData?.isOfficialRelease));

  return (
    <html lang="en" className="dark bg-background-primary">
      <head>
        <meta charSet="utf-8" />
        <meta
          name="viewport"
          content="width=device-width, initial-scale=1, viewport-fit=cover"
        />
        <Meta />
        {brand.isOfficialRelease ? (
          <>
            <link rel="icon" type="image/x-icon" href="/favicon.ico" />
            <link rel="icon" type="image/png" sizes="32x32" href="/favicon-32x32.png" />
            <link rel="icon" type="image/png" sizes="16x16" href="/favicon-16x16.png" />
            <link rel="apple-touch-icon" sizes="180x180" href="/apple-touch-icon.png" />
          </>
        ) : (
          <>
            <link rel="icon" type="image/png" sizes="32x32" href="/favicon-starred-32.png" />
            <link rel="apple-touch-icon" sizes="192x192" href="/icon-starred-192.png" />
          </>
        )}
        <Links />
      </head>
      <body className="antialiased bg-background-primary text-foreground-primary">
        <BrandProvider value={brand}>
          {children}
          <InstallPrompt />
          <ScrollRestoration />
          <Scripts />
        </BrandProvider>
      </body>
    </html>
  );
}

export default function App() {
  return (
    <Shell>
      <Outlet />
    </Shell>
  );
}

export function ErrorBoundary() {
  const error = useRouteError();

  let title = "Something Went Wrong";
  let message = "An unexpected error occurred.";

  if (isRouteErrorResponse(error)) {
    title = `${error.status} ${error.statusText}`;
    message =
      error.data?.message || "The page you requested could not be found.";
  } else if (error instanceof Error) {
    message = error.message;
  }

  return (
    <Shell>
      <div className="page-gutter flex min-h-screen items-center justify-center py-8">
        <div className="min-w-0 max-w-xl break-words text-center">
          <h1 className="text-4xl font-bold text-foreground-primary">
            {title}
          </h1>
          <p className="mt-4 text-foreground-muted">{message}</p>
          <a
            href="/"
            className={buttonStyles({ className: "mt-8" })}
          >
            Go Home
          </a>
        </div>
      </div>
    </Shell>
  );
}
