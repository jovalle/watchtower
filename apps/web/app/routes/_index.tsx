import { useState } from "react";
import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { redirect } from "@remix-run/node";
import { Form, useNavigation } from "@remix-run/react";
import { Play, Tv, Film, Users, Plus, X } from "lucide-react";
import { getPlexToken } from "~/lib/auth/session.server";
import { Button, Logo } from "~/components/ui";

const FAQ_ITEMS = [
  {
    question: "What Is Watchtower?",
    answer:
      "Watchtower is a private streaming interface for our household media library. It provides a modern, Netflix-style experience for browsing and enjoying movies and TV shows.",
  },
  {
    question: "Who Can Use Watchtower?",
    answer:
      "Watchtower is for friends and family with access to this Plex library. Ask the server owner if you need an invitation.",
  },
  {
    question: "How Do I Sign In?",
    answer:
      "Sign in using your Plex account. If you need help getting set up with Plex, just ask and we'll get you sorted.",
  },
  {
    question: "What Devices Can I Watch On?",
    answer:
      "Stream with Watchtower in your web browser on laptops, tablets, and phones, or use the native Watchtower app on Android phones, Android TV, and Google TV.",
  },
  {
    question: "How Do I Request Something to Watch?",
    answer:
      "Search for a movie or show and open its details to request it when requests are enabled. You can check your requests from your profile menu.",
  },
];

function FAQItem({ question, answer }: { question: string; answer: string }) {
  const [isOpen, setIsOpen] = useState(false);

  return (
    <div className="mb-2 overflow-hidden rounded-lg border border-border-subtle">
      <button
        type="button"
        onClick={() => setIsOpen(!isOpen)}
        aria-expanded={isOpen}
        className="flex w-full items-center justify-between bg-background-secondary px-6 py-5 text-left text-lg font-normal text-foreground-primary transition-colors hover:bg-background-elevated md:text-xl"
      >
        <span>{question}</span>
        {isOpen ? (
          <X aria-hidden="true" className="h-6 w-6 flex-shrink-0 text-foreground-primary" />
        ) : (
          <Plus aria-hidden="true" className="h-6 w-6 flex-shrink-0 text-foreground-primary" />
        )}
      </button>
      <div
        aria-hidden={!isOpen}
        style={{ visibility: isOpen ? "visible" : "hidden" }}
        className={`grid bg-background-secondary transition-[grid-template-rows,opacity,visibility] duration-300 ease-out ${
          isOpen ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"
        }`}
      >
        <div className="overflow-hidden">
          <p className="border-t border-background-primary px-6 py-5 text-lg text-foreground-secondary md:text-xl">
            {answer}
          </p>
        </div>
      </div>
    </div>
  );
}

export const meta: MetaFunction = ({ matches }) => {
  const rootData = matches.find((m) => m.id === "root")?.data as { isOfficialRelease?: boolean } | undefined;
  const title = rootData?.isOfficialRelease ? "Watchtower" : "Watchtower*";
  return [
    { title },
    { name: "description", content: "Your personal streaming experience" },
  ];
};

/**
 * Landing page loader - only checks if user is already logged in.
 * No server content is exposed to unauthenticated users.
 */
export async function loader({ request }: LoaderFunctionArgs) {
  const userToken = await getPlexToken(request);

  // If logged in, redirect to the authenticated home
  if (userToken) {
    return redirect("/app");
  }

  return null;
}

export default function Index() {
  const navigation = useNavigation();
  const isSubmitting = navigation.state === "submitting";

  return (
    <div className="min-h-screen bg-background-primary">
      {/* Hero Section - Full viewport height with background */}
      <div className="relative flex min-h-screen flex-col">
        {/* Background image */}
        <div
          className="absolute inset-0 bg-cover bg-center bg-no-repeat"
          style={{
            backgroundImage: `url("https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?q=80&w=2070&auto=format&fit=crop")`,
          }}
        />
        {/* Gradient overlay for readability */}
        <div className="absolute inset-0 bg-gradient-to-t from-background-primary via-background-primary/70 to-background-primary/50" />
        <div className="absolute inset-0 bg-gradient-to-r from-background-primary/80 via-transparent to-background-primary/80" />

        {/* Hero Content */}
        <main className="relative z-10 flex flex-1 flex-col items-center justify-center px-6 text-center">
          <div className="max-w-3xl space-y-6">
            <h1 className="sr-only">Watchtower</h1>
            <Logo className="mx-auto h-12 md:h-16 lg:h-20" />
            <p className="mx-auto max-w-xl text-lg text-foreground-secondary md:text-xl">
              Your very own movie theater. <br />
              Sit back, relax, and enjoy the collection.
            </p>

            {/* CTA Button */}
            <Form method="post" action="/auth/redirect" className="pt-4">
              <Button
                size="lg"
                type="submit"
                disabled={isSubmitting}
                className="gap-3"
              >
                {isSubmitting ? (
                  <>
                    <svg
                      className="h-5 w-5 animate-spin"
                      xmlns="http://www.w3.org/2000/svg"
                      fill="none"
                      viewBox="0 0 24 24"
                    >
                      <circle
                        className="opacity-25"
                        cx="12"
                        cy="12"
                        r="10"
                        stroke="currentColor"
                        strokeWidth="4"
                      />
                      <path
                        className="opacity-75"
                        fill="currentColor"
                        d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"
                      />
                    </svg>
                    Connecting...
                  </>
                ) : (
                  <>
                    <Play className="h-5 w-5 fill-current" />
                    Sign In with Plex
                  </>
                )}
              </Button>
            </Form>
            <p className="text-sm text-foreground-muted">A Plex account with access to this library is required.</p>
          </div>
        </main>

        {/* Scroll indicator */}
        <div className="relative z-10 flex justify-center pb-8">
          <div className="text-foreground-muted/80 transition-transform duration-500 motion-safe:animate-pulse" aria-hidden="true">
            <svg
              className="h-6 w-6"
              fill="none"
              viewBox="0 0 24 24"
              stroke="currentColor"
            >
              <path
                strokeLinecap="round"
                strokeLinejoin="round"
                strokeWidth={2}
                d="M19 14l-7 7m0 0l-7-7m7 7V3"
              />
            </svg>
          </div>
        </div>
      </div>

      {/* Features Section */}
      <section className="border-t-8 border-background-elevated bg-background-primary py-16 md:py-24">
        <div className="mx-auto max-w-6xl px-6">
          <div className="grid gap-12 md:grid-cols-3">
            {/* Feature 1 */}
            <div className="text-center">
              <div className="mx-auto mb-4 flex h-16 w-16 items-center justify-center rounded-full bg-accent-primary/10">
                <Film className="h-8 w-8 text-accent-primary" />
              </div>
              <h3 className="mb-2 text-xl font-semibold text-foreground-primary">
                Movies & Shows
              </h3>
              <p className="text-foreground-secondary">
                Browse the growing collection of films and series, all organized
                and ready to stream.
              </p>
            </div>

            {/* Feature 2 */}
            <div className="text-center">
              <div className="mx-auto mb-4 flex h-16 w-16 items-center justify-center rounded-full bg-accent-primary/10">
                <Tv className="h-8 w-8 text-accent-primary" />
              </div>
              <h3 className="mb-2 text-xl font-semibold text-foreground-primary">
                Watch Anywhere
              </h3>
              <p className="text-foreground-secondary">
                Stream Watchtower on the web, Android phones, and Android TV or
                Google TV — right from the couch or on the go.
              </p>
            </div>

            {/* Feature 3 */}
            <div className="text-center">
              <div className="mx-auto mb-4 flex h-16 w-16 items-center justify-center rounded-full bg-accent-primary/10">
                <Users className="h-8 w-8 text-accent-primary" />
              </div>
              <h3 className="mb-2 text-xl font-semibold text-foreground-primary">
                For the Family
              </h3>
              <p className="text-foreground-secondary">
                A private collection curated for friends and family. No ads, no
                subscriptions.
              </p>
            </div>
          </div>
        </div>
      </section>

      {/* FAQ Section */}
      <section className="border-t-8 border-background-elevated bg-background-primary py-12 md:py-20">
        <div className="mx-auto max-w-4xl px-6">
          <h2 className="mb-6 text-center text-2xl font-bold text-foreground-primary md:text-4xl">
            Frequently Asked Questions
          </h2>
          <div>
            {FAQ_ITEMS.map((item, index) => (
              <FAQItem
                key={index}
                question={item.question}
                answer={item.answer}
              />
            ))}
          </div>
        </div>
      </section>

      {/* Footer CTA */}
      <section className="border-t-8 border-background-elevated bg-background-primary py-16">
        <div className="mx-auto max-w-2xl px-6 text-center">
          <h2 className="mb-4 text-2xl font-bold text-foreground-primary md:text-3xl">
            Ready to Watch?
          </h2>
          <p className="mb-6 text-foreground-secondary">
            Sign in with your Plex account to get started.
          </p>
          <Form method="post" action="/auth/redirect">
            <Button
              type="submit"
              disabled={isSubmitting}
              className="gap-2"
            >
              Sign In with Plex
            </Button>
          </Form>
        </div>
      </section>

      {/* Simple Footer */}
      <footer className="border-t border-background-elevated bg-background-primary py-8">
        <div className="mx-auto max-w-6xl px-6 text-center text-sm text-foreground-muted">
          <p>Netflix raised the price. We raised the bar.</p>
        </div>
      </footer>
    </div>
  );
}
