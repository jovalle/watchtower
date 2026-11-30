import type { LinksFunction, MetaFunction } from "@remix-run/node";
import { useEffect } from "react";
import { buttonStyles, Logo } from "~/components/ui";
import { Link, useNavigate } from "@remix-run/react";
import introStyles from "~/styles/intro.css?url";

export const links: LinksFunction = () => [{ rel: "stylesheet", href: introStyles }];

export const meta: MetaFunction = () => {
  return [
    { title: "Watchtower" },
    { name: "description", content: "Welcome to Watchtower" },
  ];
};

export default function Intro() {
  const navigate = useNavigate();

  useEffect(() => {
    const timer = setTimeout(() => {
      navigate("/app");
    }, 4500);
    return () => clearTimeout(timer);
  }, [navigate]);

  return (
    <main id="intro">
      <h1 className="sr-only">Welcome to Watchtower</h1>
      <div className="intro-reduced"><Logo /></div>
      <Link to="/app" className={buttonStyles({ variant: "ghost", className: "absolute bottom-[calc(1.5rem+env(safe-area-inset-bottom,0px))] right-[calc(1.5rem+env(safe-area-inset-right,0px))] z-10" })}>Skip Intro</Link>
      <div className="netflixintro" data-letter="W">
        {/* Left vertical bar */}
        <div className="helper-1">
          <div className="effect-brush">
            {[...Array(31)].map((_, i) => <span key={i} className={`fur-${i + 1}`} />)}
          </div>
          <div className="effect-lumieres">
            {[...Array(28)].map((_, i) => <span key={i} className={`lamp-${i + 1}`} />)}
          </div>
        </div>
        {/* Diagonal */}
        <div className="helper-2">
          <div className="effect-brush">
            {[...Array(31)].map((_, i) => <span key={i} className={`fur-${i + 1}`} />)}
          </div>
        </div>
        {/* Right vertical bar */}
        <div className="helper-3">
          <div className="effect-brush">
            {[...Array(31)].map((_, i) => <span key={i} className={`fur-${i + 1}`} />)}
          </div>
        </div>
        {/* Shadow/depth element */}
        <div className="helper-4">
          <div className="effect-brush">
            {[...Array(31)].map((_, i) => <span key={i} className={`fur-${i + 1}`} />)}
          </div>
        </div>
      </div>
    </main>
  );
}
