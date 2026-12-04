export function formatWeekendGross(minor: number, currency: string) {
  const exponent = new Intl.NumberFormat("en-US", { style: "currency", currency }).resolvedOptions().maximumFractionDigits ?? 2;
  return new Intl.NumberFormat("en-US", { style: "currency", currency, minimumFractionDigits: 0, maximumFractionDigits: exponent })
    .format(minor / 10 ** exponent);
}
