// Display helpers for Person A's pages. The backend sends raw facts (UTC instants, IST days,
// rates 0-1, seconds); turning them into text happens here.

const COUNT = new Intl.NumberFormat("en-IN");

/** 197 -> "197", 125000 -> "1,25,000" (Indian digit grouping). */
export function formatCount(n: number): string {
  return COUNT.format(n);
}

/** 0.5 -> "50.0%". */
export function formatRate(rate: number): string {
  return `${(rate * 100).toFixed(1)}%`;
}

/** IST calendar day "2026-08-20" -> "20 Aug". The string is already a day, so no time-zone shift is applied. */
export function formatDay(day: string): string {
  const [y, m, d] = day.split("-").map(Number);
  return new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "short", timeZone: "UTC" }).format(
    new Date(Date.UTC(y, m - 1, d)),
  );
}

/** UTC instant -> "15:18" in IST. */
export function formatIstTime(iso: string): string {
  return new Intl.DateTimeFormat("en-IN", {
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}

/** UTC instant -> "20 Aug 2026, 15:18" in IST. */
export function formatIstDateTime(iso: string): string {
  return new Intl.DateTimeFormat("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}

/** Seconds -> "9 min", "2 h 10 min", "45 s". */
export function formatAge(seconds: number): string {
  if (seconds < 60) return `${seconds} s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return rest ? `${hours} h ${rest} min` : `${hours} h`;
}
