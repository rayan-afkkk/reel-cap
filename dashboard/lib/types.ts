export type Range = 7 | 30 | 90;
export type BuildFilter = "all" | "store";

export interface Kpis {
  today: number;
  week: number;
  month: number;
  installs: number;
  sessions: number;
  minutesPerUserDay: number;
  exports: number;
  purchases: number;
  crashes: number;
}
export interface Day { day: string; users: number; newUsers: number }
/** A labelled number. [display] and [note] are text worked out on the server (client charts can't take functions). */
export interface Item { label: string; value: number; sub?: string; display?: string; note?: string }
export interface LagRow { name: string; frames: number; janky: number; slowestMs: number }
export interface TaskRow { task: string; runs: number; avgMs: number; p90Ms: number }
/** [crashed] is false for a problem the app caught and recovered from; [during] says what it was doing then. */
export interface CrashRow { crashed: boolean; error: string; at: string; screen: string; message: string; count: number; users: number; last: string; version: string; during: string }
/** The free plan: 3 new videos a week, then the paywall. */
export interface FreeStats { people: number; videos: number; hitLimit: number; limitPaywall: number; boughtAfterLimit: number }
/** Edio Spark, the chat on the AI plan. */
export interface SparkStats { people: number; requests: number; edits: number; talk: number; failed: number; avgMs: number; trials: number }
export interface Retention { d1: number | null; d7: number | null; d30: number | null }

/** Each panel can fail on its own; the page shows the error in that card only. */
export type Panel<T> = { ok: true; data: T } | { ok: false; error: string };

export interface DashboardData {
  sample: boolean;
  kpis: Panel<Kpis>;
  daily: Panel<Day[]>;
  retention: Panel<Retention>;
  funnel: Panel<Item[]>;
  features: Panel<Item[]>;
  screens: Panel<Item[]>;
  lagScreens: Panel<LagRow[]>;
  lagDevices: Panel<LagRow[]>;
  tasks: Panel<TaskRow[]>;
  crashes: Panel<CrashRow[]>;
  answers: Panel<Record<string, Item[]>>;
  versions: Panel<Item[]>;
  countries: Panel<Item[]>;
  plans: Panel<Item[]>;
  free: Panel<FreeStats>;
  spark: Panel<SparkStats>;
}
