import { type ButtonHTMLAttributes, type ReactNode } from "react";

type ButtonVariant = "primary" | "secondary" | "secondary-light" | "ghost";
type ButtonSize = "sm" | "md" | "lg";

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  children: ReactNode;
}

const variantStyles: Record<ButtonVariant, string> = {
  // Accent color background, dark text for contrast
  primary: [
    "bg-accent-primary text-accent-foreground",
    "hover:bg-accent-hover hover:scale-[1.02]",
    "focus-visible:ring-accent-primary focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-offset-background-primary focus-visible:outline-none",
    "active:scale-[0.98]",
  ].join(" "),
  // Dark glass secondary surface with subtle translucent border
  secondary: [
    "bg-white/10 text-white border border-white/20",
    "hover:bg-white/20 hover:border-white/35 hover:scale-[1.02]",
    "focus-visible:ring-white focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-offset-background-primary focus-visible:outline-none",
    "active:scale-[0.98]",
  ].join(" "),
  // Light gray/white background, dark text - for use on dark backgrounds
  "secondary-light": [
    "bg-white/80 text-black/90",
    "hover:bg-white hover:scale-[1.02]",
    "focus-visible:ring-white focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-offset-background-primary focus-visible:outline-none",
    "active:scale-[0.98]",
  ].join(" "),
  // Transparent, white text, no border (for icon buttons)
  ghost: [
    "bg-transparent text-white",
    "hover:bg-white/10 hover:scale-[1.02]",
    "focus-visible:ring-white/50 focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-offset-background-primary focus-visible:outline-none",
    "active:scale-[0.98]",
  ].join(" "),
};

const sizeStyles: Record<ButtonSize, string> = {
  sm: "min-h-11 px-3 py-1.5 text-sm",
  md: "min-h-11 px-4 py-2 text-base",
  lg: "min-h-14 px-6 py-3 text-lg",
};

export function buttonStyles({
  variant = "primary",
  size = "md",
  className = "",
}: Pick<ButtonProps, "variant" | "size" | "className"> = {}) {
  const baseStyles =
    "inline-flex min-w-11 items-center justify-center align-middle font-medium rounded-md origin-center transition-[transform,background-color,border-color,box-shadow] duration-200 disabled:cursor-not-allowed disabled:opacity-50 disabled:pointer-events-none";
  return `${baseStyles} ${variantStyles[variant]} ${sizeStyles[size]}${className ? ` ${className}` : ""}`;
}

export function Button({
  variant = "primary",
  size = "md",
  className = "",
  children,
  ...props
}: ButtonProps) {
  return (
    <button className={buttonStyles({ variant, size, className })} {...props}>
      {children}
    </button>
  );
}
