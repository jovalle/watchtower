import { ArrowUp, ChevronDown } from "lucide-react";
import { Button } from "~/components/ui/Button";

interface AlphabetSidebarProps {
  activeLetter?: string;
  availableLetters?: string[];
  onLetterClick?: (letter: string) => void;
  onReturnToTop?: () => void;
}

const ALPHABET = ["#", ..."ABCDEFGHIJKLMNOPQRSTUVWXYZ"];

export function AlphabetSidebar({ activeLetter, availableLetters = ALPHABET, onLetterClick, onReturnToTop }: AlphabetSidebarProps) {
  return (
    <nav
      aria-label="Alphabet Navigation"
      className="fixed bottom-4 right-4 z-40 mb-safe flex items-center gap-2 rounded-full border border-border-emphasis bg-background-secondary/95 p-1.5 shadow-xl backdrop-blur-md sm:bottom-auto sm:mb-0 sm:right-3 sm:top-1/2 sm:-translate-y-1/2 sm:flex-col sm:rounded-xl sm:border-0 sm:bg-transparent sm:p-0 sm:shadow-none sm:backdrop-blur-none"
    >
      <Button
        type="button"
        variant="ghost"
        size="sm"
        className="h-11 w-11 rounded-full !px-0 bg-background-elevated sm:rounded-md"
        aria-label="Return to Top"
        onClick={() =>
          onReturnToTop
            ? onReturnToTop()
            : window.scrollTo({
                top: 0,
                behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth",
              })
        }
      >
        <ArrowUp className="h-4 w-4" aria-hidden="true" />
      </Button>
      <div className="relative">
        <select
          aria-label="Jump to Letter"
          value={activeLetter ?? ""}
          disabled={!availableLetters.length}
          onChange={(event) => onLetterClick?.(event.target.value)}
          className="h-11 min-w-[4.25rem] appearance-none rounded-full border border-border-emphasis bg-background-elevated pl-3 pr-7 text-center text-sm font-medium text-foreground-primary disabled:opacity-50 sm:rounded-md"
        >
          <option value="" disabled>
            A–Z
          </option>
          {ALPHABET.map((letter) => (
            <option key={letter} value={letter} disabled={!availableLetters.includes(letter)}>
              {letter}
            </option>
          ))}
        </select>
        <ChevronDown
          aria-hidden="true"
          className="pointer-events-none absolute right-2 top-1/2 h-4 w-4 -translate-y-1/2 text-foreground-muted"
        />
      </div>
    </nav>
  );
}
