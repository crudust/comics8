/**
 * Pure UI state types, constants, preference parsing, and listing/item helpers
 * shared by `desktop-state.svelte.ts` and the web-extension shell.
 */

import {
  isValidEpisodeListingTotal,
  type EpisodeListingTotal,
} from "../data/catalog-store.svelte";
import type { FavoriteRecord } from "../data/favorites-store.svelte";
import type { HistoryRecord } from "../data/history-store.svelte";
import type { ListingResult, PageInfo, ToonItem, EpisodeItem } from "../sources/types";

// ---------------------------------------------------------------------------------------------
// ui state enums (mirroring `com.comics8.core.model`)
// ---------------------------------------------------------------------------------------------

/** `com.comics8.desktop.ui.Screen`, narrowed to the screens the web shell routes. */
export type Screen =
  | "Browse"
  | "Series"
  | "Reader"
  | "History"
  | "Downloads"
  | "Settings"
  | "SourceManager";

/** `com.comics8.core.model.EpisodeSortOrder` (the Kotlin keys are `default`, `name_asc`, …). */
export type EpisodeSortOrder = "DEFAULT" | "NAME_ASC" | "NAME_DESC" | "DATE_DESC" | "DATE_ASC";

/** `com.comics8.core.model.ViewMode`. */
export type ViewMode = "SCROLL" | "PAGE" | "DUAL";

/** `com.comics8.core.model.ReadDirection`. */
export type ReadDirection = "RIGHT_TO_LEFT" | "LEFT_TO_RIGHT";

/** `com.comics8.core.model.SplitMode`. */
export type SplitMode = "FIT" | "SLICE";

/**
 * `com.comics8.desktop.ui.settings.SettingsCategory` — which sub-pane the settings screen shows.
 *
 * `null` is the hub (`SettingsPane` renders the five category cards); every other value routes to
 * one `*SettingsPane.kt` sub-screen. Kept as a string union so a template can compare directly.
 */
export type SettingsCategory =
  | "GENERAL"
  | "READER"
  | "SYNC_BACKUP"
  | "NETWORK_DOWNLOAD"
  | "ABOUT";

/** `com.comics8.core.i18n.AppLanguage` — `AUTO` follows the system locale. */
export type AppLanguage = "AUTO" | "KO" | "EN" | "JA" | "ZH_CN" | "ZH_TW";

/** `com.comics8.core.model.ProxyType`. */
export type ProxyType = "DIRECT" | "SERVER" | "CUSTOM_HTTP" | "CUSTOM_SOCKS";

/** `com.comics8.core.model.CustomProxyConfig`. */
export type CustomProxyConfig = {
  host: string;
  port: number;
  username: string;
  password: string;
};

/** `com.comics8.core.model.NetworkSettings`. */
export type NetworkSettings = {
  proxyType: ProxyType;
  customProxy: CustomProxyConfig;
};

export const SETTINGS_CATEGORIES: readonly SettingsCategory[] = [
  "GENERAL",
  "READER",
  "SYNC_BACKUP",
  "NETWORK_DOWNLOAD",
  "ABOUT",
];

export const APP_LANGUAGES: readonly AppLanguage[] = [
  "AUTO",
  "KO",
  "EN",
  "JA",
  "ZH_CN",
  "ZH_TW",
];

export const PROXY_TYPES: readonly ProxyType[] = [
  "DIRECT",
  "SERVER",
  "CUSTOM_HTTP",
  "CUSTOM_SOCKS",
];

export const EMPTY_NETWORK_SETTINGS: NetworkSettings = {
  proxyType: "DIRECT",
  customProxy: { host: "", port: 1080, username: "", password: "" },
};

export const EPISODE_SORT_ORDERS: readonly EpisodeSortOrder[] = [
  "DEFAULT",
  "NAME_ASC",
  "NAME_DESC",
  "DATE_DESC",
  "DATE_ASC",
];
export const VIEW_MODES: readonly ViewMode[] = ["SCROLL", "PAGE", "DUAL"];
export const READ_DIRECTIONS: readonly ReadDirection[] = ["RIGHT_TO_LEFT", "LEFT_TO_RIGHT"];
export const SPLIT_MODES: readonly SplitMode[] = ["FIT", "SLICE"];

/** One catalog tab; `BrowseTab.Remote` when `kind === "catalog"`, `BrowseTab.Favorite` otherwise. */
export type DesktopBrowseTab =
  | {
      kind: "catalog";
      /** Stable identity: `${sourceId}:${catalogId}`. */
      id: string;
      sourceId: string;
      catalogId: string;
      label: string;
      paginated: boolean;
    }
  | {
      kind: "favorite";
      id: string;
      sourceId: string;
      catalogId: "FAVORITE";
      label: string;
      paginated: false;
    };

/**
 * `com.comics8.core.model.EpisodeListingTotal`, reduced to what the web read model needs.
 *
 * The persisted row adds `updatedAt` (`EpisodeListingTotal` in `data/catalog-store.svelte.ts`),
 * which is storage metadata rather than a rendering input, so it does not leak into the `$state`
 * map the views diff against.
 */
export type CatalogTotal = {
  count: number;
  lastPage: number;
  pageSize: number;
  delta: number;
};

/** Drops the storage metadata so a persisted row can be mirrored into `DesktopStore.catalogTotals`. */
export function toCatalogTotal(total: EpisodeListingTotal): CatalogTotal {
  return {
    count: total.count,
    lastPage: total.lastPage,
    pageSize: total.pageSize,
    delta: total.delta,
  };
}

/** Every persisted row as `CatalogTotal`s, keyed by `WorkId.storageKey()`. */
export function mapCatalogTotals(
  stored: Record<string, EpisodeListingTotal>,
): Record<string, CatalogTotal> {
  const out: Record<string, CatalogTotal> = {};
  for (const [key, total] of Object.entries(stored)) {
    if (isValidEpisodeListingTotal(total)) out[key] = toCatalogTotal(total);
  }
  return out;
}

/** Per-series viewer override, the web twin of the desktop `ReaderSettingRecord`. */
export type DesktopReaderSetting = {
  viewMode: ViewMode;
  readDirection: ReadDirection;
  splitMode: SplitMode;
};

/** A `ToonItem` stamped with the source that produced it (web stand-in for `ToonItem.sourceId`). */
export type DesktopToonItem = ToonItem & {
  sourceId?: string;
  isFavorite?: boolean;
  readProgress?: string | null;
};

/** An `EpisodeItem` plus the read state the desktop model carries on the same type. */
export type DesktopEpisodeItem = EpisodeItem & {
  mtime?: number | null;
  isRead?: boolean;
  readAt?: number | null;
  /** Persisted reader page, sign-encoded exactly like `ReaderProgress.encodePage`. */
  lastReadPage?: number;
};

export interface ReleaseHistoryItem {
  versionName: string;
  versionCode: number;
  date: string;
  platform: string;
  releaseNotes: string;
}

export interface DesktopUpdateState {
  isChecking: boolean;
  hasUpdate: boolean;
  currentVersion: string;
  latestVersion: string;
  downloadUrl: string;
  releaseNotes: string;
  error: string | null;
  history: ReleaseHistoryItem[];
}

// ---------------------------------------------------------------------------------------------
// constants & preference parsing
// ---------------------------------------------------------------------------------------------

/** Desktop's default source for local/library entries. */
export const LOCAL_SOURCE = "local";
/** Debounce before a page turn is written to the history store (`pageSaveJob` delay). */
export const PAGE_SAVE_DEBOUNCE_MS = 400;
/** `JsPackStore.MAX_SCRIPT_BYTES` — an oversized plugin file is rejected before it is read. */
export const MAX_SOURCE_SCRIPT_BYTES = 2 * 1024 * 1024;
/** `chrome.storage.local` key holding desktop-side preferences (active source, sort, viewer). */
export const DESKTOP_PREFS_KEY = "comics8.desktop.prefs";
/** `chrome.storage.local` key holding `SourceBindingManager` local-to-canonical source id bindings. */
export const SOURCE_BINDINGS_KEY = "comics8.sources.bindings";
/** Maximum concurrent background episode metadata sweeps (`syncSemaphore = Semaphore(3)`). */
export const EPISODE_SYNC_CONCURRENCY = 3;

export type DesktopPrefs = {
  activeSourceId: string | null;
  /** `ApplicationPrefs`'s stored `app_language` code (`AppLanguage.code`, `""` = AUTO). */
  appLanguage: AppLanguage;
  episodeSortOrders: Record<string, EpisodeSortOrder>;
  readerSettings: Record<string, DesktopReaderSetting>;
  /** `NetworkSettingsStorage`-equivalent proxy configuration. */
  networkSettings: NetworkSettings;
  /** `SourcePrefs.setInstalledIds` order: `local` first, then storage, then online sources. */
  sourceOrder: string;
  /** `SourcePrefs.setEnabled` — an id missing here is a source the user switched off. */
  enabledSourceIds: string;
};

export function emptyPrefs(): DesktopPrefs {
  return {
    activeSourceId: null,
    appLanguage: "AUTO",
    episodeSortOrders: {},
    readerSettings: {},
    networkSettings: { proxyType: "DIRECT", customProxy: { ...EMPTY_NETWORK_SETTINGS.customProxy } },
    sourceOrder: "",
    enabledSourceIds: "",
  };
}

/** `SourcePrefs.parseIdList`: a comma separated preference string with blanks dropped. */
export function parseIdList(value: unknown): string[] {
  if (typeof value !== "string") return [];
  return value
    .split(",")
    .map((entry) => entry.trim())
    .filter((entry) => entry !== "");
}

/** `SourcePrefs.formatIdList`: the same list back as the stored preference string. */
export function formatIdList(ids: readonly string[]): string {
  return ids.filter((id) => id.trim() !== "").join(",");
}

function isOneOf<T extends string>(value: unknown, allowed: readonly T[]): value is T {
  return typeof value === "string" && (allowed as readonly string[]).includes(value);
}

export function parsePrefs(value: unknown): DesktopPrefs {
  const prefs = emptyPrefs();
  if (typeof value !== "object" || value === null) return prefs;
  const record = value as Partial<DesktopPrefs>;
  if (typeof record.activeSourceId === "string" && record.activeSourceId.trim() !== "") {
    prefs.activeSourceId = record.activeSourceId;
  }
  const orders = record.episodeSortOrders;
  if (typeof orders === "object" && orders !== null) {
    for (const [sourceId, order] of Object.entries(orders)) {
      if (isOneOf(order, EPISODE_SORT_ORDERS)) prefs.episodeSortOrders[sourceId] = order;
    }
  }
  if (isOneOf(record.appLanguage, APP_LANGUAGES)) prefs.appLanguage = record.appLanguage;
  const network = record.networkSettings;
  if (typeof network === "object" && network !== null) {
    const candidate = network as Partial<NetworkSettings>;
    const proxy = candidate.customProxy;
    prefs.networkSettings = {
      proxyType: isOneOf(candidate.proxyType, PROXY_TYPES) ? candidate.proxyType : "DIRECT",
      customProxy: {
        host: typeof proxy?.host === "string" ? proxy.host : "",
        port:
          typeof proxy?.port === "number" && proxy.port >= 1 && proxy.port <= 65535
            ? Math.trunc(proxy.port)
            : 1080,
        username: typeof proxy?.username === "string" ? proxy.username : "",
        password: typeof proxy?.password === "string" ? proxy.password : "",
      },
    };
  }
  const settings = record.readerSettings;
  if (typeof settings === "object" && settings !== null) {
    for (const [key, setting] of Object.entries(settings)) {
      if (typeof setting !== "object" || setting === null) continue;
      const candidate = setting as Partial<DesktopReaderSetting>;
      if (
        !isOneOf(candidate.viewMode, VIEW_MODES) ||
        !isOneOf(candidate.readDirection, READ_DIRECTIONS) ||
        !isOneOf(candidate.splitMode, SPLIT_MODES)
      ) {
        continue;
      }
      prefs.readerSettings[key] = {
        viewMode: candidate.viewMode,
        readDirection: candidate.readDirection,
        splitMode: candidate.splitMode,
      };
    }
  }
  prefs.sourceOrder = parseIdList(record.sourceOrder).join(",");
  prefs.enabledSourceIds = parseIdList(record.enabledSourceIds).join(",");
  return prefs;
}

export function chromeStorageArea(): chrome.storage.StorageArea | null {
  if (typeof chrome === "undefined" || !chrome.storage?.local) return null;
  return chrome.storage.local;
}

// ---------------------------------------------------------------------------------------------
// page info normalisation & list/item conversions
// ---------------------------------------------------------------------------------------------

/**
 * Pagination keys a plugin may report, at the result level or inside `pageInfo`.
 *
 * The plugin guide only documents `{ currentPage, lastPage }`, but sources in the wild (and older
 * scripts) use `page` / `maxPage` / `total_pages`, sometimes on the listing object instead of on a
 * nested `pageInfo`. {@link normalisePageInfo} accepts every spelling so a catalog never silently
 * loses its page bar, exactly like the desktop host reads `pageInfo.lastPage` with a fallback.
 */
export type PageInfoLike = {
  currentPage?: unknown;
  page?: unknown;
  lastPage?: unknown;
  maxPage?: unknown;
  total_pages?: unknown;
  totalPages?: unknown;
  pageInfo?: PageInfoLike | null;
};

/** A 1-indexed page pair plus whether the plugin actually reported a total. */
export type NormalisedPageInfo = PageInfo & {
  /**
   * `false` when no total was reported (`lastPage` then equals `currentPage`). The browse page bar
   * keeps working in that case: it labels the page `"N / ?"` instead of inventing a denominator.
   */
  lastPageKnown: boolean;
};

function asRecord(value: unknown): Record<string, unknown> | null {
  return typeof value === "object" && value !== null && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

/** Strictly positive integer from a number or a numeric string; `null` for anything else. */
function toPositiveInt(value: unknown): number | null {
  const parsed =
    typeof value === "number"
      ? value
      : typeof value === "string" && value.trim() !== ""
        ? Number.parseInt(value.trim(), 10)
        : Number.NaN;
  if (!Number.isFinite(parsed)) return null;
  const int = Math.trunc(parsed);
  return int > 0 ? int : null;
}

/**
 * `normalisePageInfo`: 1-indexed pages, `lastPage` never below `currentPage`.
 *
 * Accepts the whole listing result as well as a bare page-info object, and reads every convention a
 * plugin may use, in the documented order:
 * `currentPage ?? page ?? result.currentPage ?? result.page ?? fallback` and
 * `lastPage ?? maxPage ?? result.lastPage ?? result.maxPage ?? result.total_pages`.
 */
export function normalisePageInfo(
  source: PageInfoLike | unknown,
  fallback: number,
): NormalisedPageInfo {
  const outer = asRecord(source) ?? {};
  // A nested `pageInfo` wins, but a partial one still falls through to the result-level keys.
  const info = asRecord(outer.pageInfo) ?? outer;

  const currentPage =
    toPositiveInt(info.currentPage) ??
    toPositiveInt(info.page) ??
    toPositiveInt(outer.currentPage) ??
    toPositiveInt(outer.page) ??
    Math.max(1, Math.trunc(Number(fallback) || 1));

  const lastPage =
    toPositiveInt(info.lastPage) ??
    toPositiveInt(info.maxPage) ??
    toPositiveInt(info.total_pages) ??
    toPositiveInt(info.totalPages) ??
    toPositiveInt(outer.lastPage) ??
    toPositiveInt(outer.maxPage) ??
    toPositiveInt(outer.total_pages) ??
    toPositiveInt(outer.totalPages) ??
    null;

  return {
    currentPage,
    lastPage: Math.max(currentPage, lastPage ?? currentPage),
    lastPageKnown: lastPage !== null,
  };
}

/**
 * Episode total a plugin reported on the page itself, if any.
 *
 * The documented `PageInfo` only carries `currentPage`/`lastPage`, so a plugin that knows the real
 * episode count states it as an extra field. Every spelling a source may use is read, at the result
 * level first and then inside `pageInfo`, mirroring the documented-to-loose order of
 * {@link normalisePageInfo}.
 */
export function reportedEpisodeTotal(result: unknown): number | null {
  const outer = asRecord(result) ?? {};
  const info = asRecord(outer.pageInfo) ?? {};
  for (const container of [outer, info]) {
    for (const field of ["total", "totalItems", "itemCount", "totalEpisodes"] as const) {
      const total = toPositiveInt(container[field]);
      if (total !== null) return total;
    }
  }
  return null;
}

/** Drops repeated cards; some sources paginate sloppily (same rule as `views/display.ts`). */
export function dedupeSeries(list: readonly ToonItem[]): ToonItem[] {
  const seen = new Set<string>();
  const out: ToonItem[] = [];
  for (const item of list) {
    const key = `${item.id}\u0000${item.entryEpisodeId ?? ""}`;
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(item);
  }
  return out;
}

/** Drops repeated chapters by `wrId` (falling back to `href`). */
export function dedupeEpisodeList(list: readonly DesktopEpisodeItem[]): DesktopEpisodeItem[] {
  const seen = new Set<string>();
  const out: DesktopEpisodeItem[] = [];
  for (const episode of list) {
    const key = episode.wrId || episode.href;
    if (!key || seen.has(key)) continue;
    seen.add(key);
    out.push(episode);
  }
  return out;
}

export function describeError(cause: unknown, fallback: string): string {
  const message =
    cause instanceof Error
      ? cause.message
      : typeof cause === "string"
        ? cause
        : "";
  const trimmed = message.trim();
  return trimmed === "" ? fallback : trimmed;
}

/** Accepts both `ToonItem[]` (`LoadedSource`) and `ListingResult` (sandbox bridge). */
export function toonListFromSearchResult(
  result: ToonItem[] | ListingResult | undefined,
): ToonItem[] {
  if (Array.isArray(result)) return result;
  if (result && Array.isArray(result.items)) return result.items;
  return [];
}

/** `ReadHistoryRecord.toToonItem()` — the web history row has no `href`, so it stays blank. */
export function toonItemFromHistory(record: HistoryRecord): DesktopToonItem {
  return {
    id: record.toonId,
    title: record.title,
    thumbUrl: record.thumbUrl,
    href: "",
    genre: "",
    updatedAt: null,
    sourceId: record.sourceId,
  };
}

export function favoriteToToon(record: FavoriteRecord): DesktopToonItem {
  return {
    id: record.id,
    title: record.title,
    thumbUrl: record.thumbUrl,
    href: record.href,
    genre: record.genre,
    updatedAt: record.updatedAt,
    sourceId: record.sourceId,
    isFavorite: true,
  };
}
