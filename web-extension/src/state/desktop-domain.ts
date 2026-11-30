/**
 * Pure domain rules ported from `core` (`ReaderDomain`, `RepositoryTransforms`,
 * `EpisodeSortOrder`, `NaturalSort`, `UpdateDates`, `BrowseTab`, `AppUpdateChecker`).
 */

import {
  describesListingShape,
  isValidEpisodeListingTotal,
  type EpisodeListingTotal,
} from "../data/catalog-store.svelte";
import type { EpisodeItem } from "../sources/types";
import type { SyncCatalogRow } from "../sync/sync-client";
import {
  LOCAL_SOURCE,
  type CatalogTotal,
  type DesktopBrowseTab,
  type DesktopEpisodeItem,
  type EpisodeSortOrder,
} from "./desktop-types";

// ---------------------------------------------------------------------------------------------
// pure port of ReaderDomain episode navigation
// ---------------------------------------------------------------------------------------------

export type EpisodeNavigation =
  | { kind: "in-current-page"; index: number }
  | { kind: "load-page"; page: number; edge: "FIRST" | "LAST" }
  | { kind: "none" };

const NO_NAVIGATION: EpisodeNavigation = { kind: "none" };

/** `EpisodeSortOrder.isAscending`. Ascending means "1화 → 최신화" inside the loaded page. */
export function isAscendingOrder(order: EpisodeSortOrder): boolean {
  return order === "NAME_ASC" || order === "DATE_ASC";
}

/** `ReaderDomain.nextEpisode`: the next chapter, a neighbouring episode page, or nothing. */
export function nextEpisodeNavigation(
  currentIndex: number,
  itemCount: number,
  currentPage: number,
  sortOrder: EpisodeSortOrder = "DEFAULT",
): EpisodeNavigation {
  if (currentIndex < 0 || itemCount <= 0) return NO_NAVIGATION;
  if (isAscendingOrder(sortOrder)) {
    return currentIndex < itemCount - 1
      ? { kind: "in-current-page", index: currentIndex + 1 }
      : NO_NAVIGATION;
  }
  // Newest-first: index 0 is the newest, so "next" walks towards the older episodes.
  if (currentIndex >= 1) return { kind: "in-current-page", index: currentIndex - 1 };
  if (currentIndex === 0 && currentPage > 1) {
    return { kind: "load-page", page: currentPage - 1, edge: "LAST" };
  }
  return NO_NAVIGATION;
}

/** `ReaderDomain.prevEpisode`: the previous chapter, a neighbouring episode page, or nothing. */
export function prevEpisodeNavigation(
  currentIndex: number,
  itemCount: number,
  currentPage: number,
  lastPage: number,
  sortOrder: EpisodeSortOrder = "DEFAULT",
): EpisodeNavigation {
  if (currentIndex < 0 || itemCount <= 0) return NO_NAVIGATION;
  if (isAscendingOrder(sortOrder)) {
    return currentIndex >= 1
      ? { kind: "in-current-page", index: currentIndex - 1 }
      : NO_NAVIGATION;
  }
  if (currentIndex < itemCount - 1) return { kind: "in-current-page", index: currentIndex + 1 };
  if (currentIndex === itemCount - 1 && currentPage < lastPage) {
    return { kind: "load-page", page: currentPage + 1, edge: "FIRST" };
  }
  return NO_NAVIGATION;
}

/** `ReaderDomain.clampPage`. */
export function clampPage(page: number, lastPage: number): number {
  const safeLast = Math.max(1, Math.trunc(lastPage));
  return Math.min(Math.max(Math.trunc(page), 1), safeLast);
}

/** `ReaderProgress.isCompleted(persistedPage)` / `decodePage` / `startPageOnOpen`. */
export function isCompletedPage(persistedPage: number): boolean {
  return persistedPage < 0;
}

export function decodeReaderPage(persistedPage: number): number {
  return persistedPage < 0
    ? -persistedPage - 1
    : Math.max(0, Math.trunc(persistedPage));
}

export function startPageOnOpen(persistedPage: number): number {
  return isCompletedPage(persistedPage) ? 0 : decodeReaderPage(persistedPage);
}

// ---------------------------------------------------------------------------------------------
// progress badges (`ProgressDisplayMode`) and episode position (`ReaderDomain.episodePosition`)
// ---------------------------------------------------------------------------------------------

/**
 * `com.comics8.core.model.ProgressDisplayMode`, narrowed to the two modes a JS pack can declare
 * (`ProgressDisplay` in `sources/types.ts`) plus the `local` / `network-` default.
 */
export type ProgressDisplayMode = "LATEST_EPISODE" | "READ_COUNT";

/** `ProgressDisplayMode.defaultFor(sourceId)`: storage sources count chapters, remote ones count up. */
export function defaultProgressDisplayMode(sourceId: string): ProgressDisplayMode {
  return sourceId === LOCAL_SOURCE || sourceId.startsWith("network-")
    ? "READ_COUNT"
    : "LATEST_EPISODE";
}

/** `EpisodeListingTotal.isValid`: an uncounted work has no denominator, so it has no badge. */
export function isCountedTotal(total: CatalogTotal | undefined): total is CatalogTotal {
  return isValidEpisodeListingTotal(total);
}

/**
 * One `SyncCatalogRow` as a storable total, or `null` when it does not describe a counted listing.
 *
 * The server only emits rows that carry a listing shape (`emit_catalog`), but a row from an older
 * client can still arrive without one; `EpisodeListingTotal.isValid` then rejects it instead of the
 * badge adopting a number that was never counted end to end.
 */
export function catalogTotalFromRow(row: SyncCatalogRow): EpisodeListingTotal | null {
  const count = Math.trunc(Number(row.totalEpisodes ?? 0));
  if (!Number.isFinite(count) || count <= 0) return null;
  // The server always emits the whole shape (`emit_catalog`); the fallbacks only cover a row from
  // an older client. A row whose shape is present but impossible (`0` pages) stays invalid and is
  // dropped, exactly like `SyncCatalogWire.total()` + `fromStored`.
  const total: EpisodeListingTotal = {
    count,
    lastPage: Math.trunc(Number(row.lastPage ?? 1)),
    pageSize: Math.trunc(Number(row.pageSize ?? 100)),
    delta: Math.trunc(Number(row.delta ?? 0)) || 0,
    updatedAt:
      typeof row.updatedAt === "number" && Number.isFinite(row.updatedAt)
        ? Math.trunc(row.updatedAt)
        : undefined,
  };
  return isValidEpisodeListingTotal(total) ? total : null;
}

/**
 * `ProgressDisplayMode.format(lastReadOrder, total, readCount)`.
 *
 * `null` means "render nothing": `EpisodeListingTotal.kt` is explicit that a number derived from
 * `lastPage * pageSize` is a guess, so an uncounted work shows no badge instead of a wrong one.
 */
export function formatProgressBadge(
  mode: ProgressDisplayMode,
  lastReadOrder: number,
  total: CatalogTotal | undefined,
  readCount: number,
): string | null {
  if (!isCountedTotal(total)) return null;
  if (mode === "READ_COUNT") {
    return readCount > 0 ? `${readCount}/${total.count}` : `${total.count}화`;
  }
  return lastReadOrder > 0 ? `${lastReadOrder}/${total.count}` : `${total.count}화`;
}

/**
 * `EpisodeListingTotal.needsRefresh(lastReadOrder)`.
 *
 * Whether a stored count should be refreshed from the tail page on the browse screen:
 * when the reader has not caught up (`lastReadOrder < count`), or no progress exists yet (`0`).
 */
export function needsEpisodeTotalRefresh(
  total: CatalogTotal,
  lastReadOrder: number,
): boolean {
  return isCountedTotal(total) && lastReadOrder < total.count;
}

/**
 * `RepositoryTransforms.historyProgress(existingTotal, existingReadOrder, counted)`.
 *
 * Returns the updated `(lastReadOrder, totalEpisodes)` pair when a counted total changes the
 * history row, or `null` when nothing needs to be written.
 */
export function historyProgress(
  existingTotal: number,
  existingReadOrder: number,
  counted: CatalogTotal | EpisodeListingTotal,
): { lastReadOrder: number; totalEpisodes: number } | null {
  if (!isCountedTotal(counted)) return null;
  const clampedOrder =
    existingReadOrder > counted.count ? counted.count : existingReadOrder;
  if (existingTotal === counted.count && clampedOrder === existingReadOrder) {
    return null;
  }
  return { lastReadOrder: clampedOrder, totalEpisodes: counted.count };
}

/**
 * `RepositoryTransforms.needsEpisodeSync(knownTotal, lastReadOrder, thumbUrl, isFavorite)`.
 *
 * Decides whether a browse/search/favorite card needs a background episode metadata fetch:
 * 1. The work has never been counted (`!isCountedTotal(knownTotal)`), or
 * 2. The work is a favorite (`isFavorite`), or
 * 3. The reader has not caught up with the stored count (`needsRefresh(lastReadOrder)`), or
 * 4. The card is missing a cover thumbnail (`thumbUrl` is blank).
 */
export function needsEpisodeSync(
  knownTotal: CatalogTotal | undefined,
  lastReadOrder: number,
  thumbUrl: string | null | undefined,
  isFavorite = false,
): boolean {
  const uncounted = !isCountedTotal(knownTotal);
  const unreadRemains =
    isCountedTotal(knownTotal) && needsEpisodeTotalRefresh(knownTotal, lastReadOrder);
  const missingThumb = (thumbUrl ?? "").trim() === "";
  return uncounted || isFavorite || unreadRemains || missingThumb;
}

/** `DesktopToonRepository.hostOfOrigin(origin)`: lowercase host without `www.`. */
export function hostOfOrigin(origin: string | null | undefined): string {
  const raw = (origin ?? "").trim();
  if (!raw) return "";
  try {
    return new URL(raw).hostname.replace(/^www\./i, "").toLowerCase();
  } catch {
    return "";
  }
}

// ---------------------------------------------------------------------------------------------
// listing totals (`core/src/main/kotlin/model/RepositoryTransforms.kt`)
// ---------------------------------------------------------------------------------------------

/** One loaded episode page, in the shape `RepositoryTransforms` consumes. */
export type EpisodePageShape = {
  items: readonly unknown[];
  currentPage: number;
  lastPage: number;
};

/**
 * A page the caller already fetched (`DesktopToonRepository.fetchEpisodeMetadata`'s `knownPage`).
 *
 * `reported` carries the total the plugin stated on that page, so a source that knows its own
 * episode count never has to be swept.
 */
export type KnownEpisodePage = EpisodePageShape & {
  items: readonly EpisodeItem[];
  reported?: number | null;
};

/** `RepositoryTransforms.EpisodeMetadata` — the counted total plus a thumbnail the listing supplied. */
export type EpisodeMetadata = {
  /** `null` until the listing has been counted end to end. */
  total: EpisodeListingTotal | null;
  thumbUrl: string | null;
};

/** First non-blank episode thumbnail of a page (the desktop's `items.firstOrNull()?.thumbUrl`). */
export function firstThumb(items: readonly EpisodeItem[]): string | null {
  for (const item of items) {
    const thumb = (item.thumbUrl ?? "").trim();
    if (thumb !== "") return thumb;
  }
  return null;
}

/**
 * `RepositoryTransforms.totalFromPage`.
 *
 * Recomputes the total from a freshly loaded tail page using the correction learned by
 * {@link countEpisodeListing}. When the listing has only one page, the page itself is the entire
 * listing and produces a verified total directly, without a prior stored shape.
 *
 * Returns `null` when the page is not the listing's tail, or when its shape no longer matches the
 * count: both mean the correction describes a different listing and it has to be recounted.
 */
export function totalFromPage(
  page: EpisodePageShape,
  pageSize: number,
  known: EpisodeListingTotal | null | undefined,
): EpisodeListingTotal | null {
  const lastPage = Math.max(1, Math.trunc(page.lastPage));
  const safePageSize = Math.max(1, Math.trunc(pageSize));
  if (clampPage(page.currentPage, lastPage) !== lastPage) return null;
  const items = page.items.length;
  if (items === 0) return null;
  if (lastPage === 1) {
    const single: EpisodeListingTotal = {
      count: items,
      lastPage: 1,
      pageSize: safePageSize,
      delta: 0,
    };
    return isCountedTotal(single) ? single : null;
  }
  if (!isCountedTotal(known ?? undefined) || !describesListingShape(known, lastPage, safePageSize)) {
    return null;
  }
  const total: EpisodeListingTotal = {
    count: Math.max(
      0,
      (lastPage - 1) * safePageSize + items + Math.trunc((known as EpisodeListingTotal).delta),
    ),
    lastPage,
    pageSize: safePageSize,
    delta: Math.trunc((known as EpisodeListingTotal).delta),
  };
  return isCountedTotal(total) ? total : null;
}

/**
 * `RepositoryTransforms.countEpisodeListing`.
 *
 * Counts every page of an episode listing. This is the only way a total is ever produced from
 * scratch.
 *
 * Returns `null` when any page cannot be read (or a middle page is unexpectedly empty): a partial
 * sweep must never be turned into a total, because the missing pages are exactly the ones that
 * would be guessed.
 */
export async function countEpisodeListing(
  pageSize: number,
  loadPage: (page: number) => Promise<EpisodePageShape> | EpisodePageShape,
): Promise<EpisodeListingTotal | null> {
  const safePageSize = Math.max(1, Math.trunc(pageSize));
  const first = await loadPage(1);
  const lastPage = Math.max(1, Math.trunc(first.lastPage));
  if (first.items.length === 0) return null;

  let counted = first.items.length;
  let tailItems = lastPage === 1 ? first.items.length : 0;
  for (let page = 2; page <= lastPage; page += 1) {
    let loaded: EpisodePageShape;
    try {
      loaded = await loadPage(page);
    } catch {
      return null;
    }
    if (loaded.items.length === 0) return null;
    counted += loaded.items.length;
    if (page === lastPage) tailItems = loaded.items.length;
  }
  // `naive` assumes every page but the tail is full; anything shorter (short middle pages) lands
  // in `delta`, while the tail stays a live value so added/removed newest episodes still move the
  // total even when the page count does not change.
  const naive = (lastPage - 1) * safePageSize + tailItems;
  return {
    count: counted,
    lastPage,
    pageSize: safePageSize,
    delta: counted - naive,
  };
}

/** What {@link episodePosition} can say about one chapter; both halves may be unknown. */
export type EpisodePosition = {
  /** 1-based position counted from the oldest chapter, or `null` when it cannot be trusted. */
  readOrder: number | null;
  /** Index of the next (newer) chapter inside the loaded page, or `null` at the newest edge. */
  nextEpisodeIndex: number | null;
};

/**
 * `ReaderDomain.episodePosition`.
 *
 * Only a counted total may bound the order: clamping against a guess truncates how far the user
 * actually read, so an uncounted work on a partially loaded page simply has no order.
 */
export function episodePosition(
  episodeIds: readonly string[],
  currentEpisodeId: string,
  currentPage: number,
  lastPage: number,
  knownTotal: CatalogTotal | undefined,
  pageSize = 100,
): EpisodePosition {
  const safeLastPage = Math.max(1, Math.trunc(lastPage));
  const safeCurrentPage = clampPage(currentPage, safeLastPage);
  const itemCount = episodeIds.length;
  const currentIndex = episodeIds.indexOf(currentEpisodeId);
  const safePageSize = Math.max(1, Math.trunc(pageSize));
  const total = isCountedTotal(knownTotal) ? knownTotal : null;

  const readOrder =
    currentIndex >= 0 && itemCount > 0
      ? safeCurrentPage === safeLastPage
        ? Math.max(1, itemCount - currentIndex)
        : total !== null
          ? Math.min(
              Math.max(1, total.count - ((safeCurrentPage - 1) * safePageSize + currentIndex)),
              total.count,
            )
          : null
      : null;

  return {
    readOrder,
    nextEpisodeIndex:
      currentIndex >= 1 && currentIndex < itemCount ? currentIndex - 1 : null,
  };
}

// ---------------------------------------------------------------------------------------------
// pure port of EpisodeSortOrder.sortedWithOrder / NaturalSort / UpdateDates.parseScore
// ---------------------------------------------------------------------------------------------

function isDigit(value: string): boolean {
  return value >= "0" && value <= "9";
}

/**
 * `core/src/main/kotlin/source/local/NaturalSort.kt`: digit runs compare numerically (`1` == `01`,
 * shorter raw run first), everything else compares case-insensitively, original string last.
 */
export function naturalCompare(a: string | null | undefined, b: string | null | undefined): number {
  const left = a ?? "";
  const right = b ?? "";
  if (left === right) return 0;

  let ia = 0;
  let ib = 0;
  const lenA = left.length;
  const lenB = right.length;

  while (ia < lenA && ib < lenB) {
    const digitA = isDigit(left[ia] as string);
    const startA = ia;
    while (ia < lenA && isDigit(left[ia] as string) === digitA) ia += 1;
    const endA = ia;

    const digitB = isDigit(right[ib] as string);
    const startB = ib;
    while (ib < lenB && isDigit(right[ib] as string) === digitB) ib += 1;
    const endB = ib;

    if (digitA && digitB) {
      let nonZeroA = startA;
      while (nonZeroA < endA && left[nonZeroA] === "0") nonZeroA += 1;
      let nonZeroB = startB;
      while (nonZeroB < endB && right[nonZeroB] === "0") nonZeroB += 1;

      const numLenA = endA - nonZeroA;
      const numLenB = endB - nonZeroB;
      if (numLenA !== numLenB) return numLenA - numLenB;

      for (let k = 0; k < numLenA; k += 1) {
        const ca = left[nonZeroA + k] as string;
        const cb = right[nonZeroB + k] as string;
        if (ca !== cb) return ca.charCodeAt(0) - cb.charCodeAt(0);
      }

      const rawLenA = endA - startA;
      const rawLenB = endB - startB;
      if (rawLenA !== rawLenB) return rawLenA - rawLenB;
    } else {
      const tokenLenA = endA - startA;
      const tokenLenB = endB - startB;
      const shared = Math.min(tokenLenA, tokenLenB);
      for (let k = 0; k < shared; k += 1) {
        const ca = left[startA + k] as string;
        const cb = right[startB + k] as string;
        if (ca === cb) continue;
        const upperA = ca.toUpperCase();
        const upperB = cb.toUpperCase();
        if (upperA !== upperB) return upperA < upperB ? -1 : 1;
        const lowerA = ca.toLowerCase();
        const lowerB = cb.toLowerCase();
        if (lowerA !== lowerB) return lowerA < lowerB ? -1 : 1;
      }
      if (tokenLenA !== tokenLenB) return tokenLenA - tokenLenB;
    }
  }

  const remainingA = countRemainingTokens(left, ia);
  const remainingB = countRemainingTokens(right, ib);
  if (remainingA !== remainingB) return remainingA - remainingB;

  return left < right ? -1 : left > right ? 1 : 0;
}

function countRemainingTokens(value: string, from: number): number {
  if (from >= value.length) return 0;
  let count = 0;
  let i = from;
  while (i < value.length) {
    const digit = isDigit(value[i] as string);
    count += 1;
    while (i < value.length && isDigit(value[i] as string) === digit) i += 1;
  }
  return count;
}

/**
 * `UpdateDates.parseScore`: listings expose `MM.DD`, episode pages `YY.MM.DD`, so a plain string
 * comparison is wrong. Two-part dates get the year inferred from `today`.
 */
export function parseUpdateScore(
  value: string | null | undefined,
  today: Date = new Date(),
): number {
  if (typeof value !== "string") return 0;
  const trimmed = value.trim();
  if (trimmed === "") return 0;
  const parts = trimmed.split(".");
  const toInt = (raw: string | undefined): number => {
    const number = Number.parseInt(raw ?? "", 10);
    return Number.isFinite(number) ? number : Number.NaN;
  };
  if (parts.length === 3) {
    const yy = toInt(parts[0]);
    const mm = toInt(parts[1]);
    const dd = toInt(parts[2]);
    if (!Number.isFinite(yy) || !Number.isFinite(mm) || !Number.isFinite(dd)) return 0;
    return yy * 10000 + mm * 100 + dd;
  }
  if (parts.length === 2) {
    const mm = toInt(parts[0]);
    const dd = toInt(parts[1]);
    if (!Number.isFinite(mm) || !Number.isFinite(dd)) return 0;
    const thisYear = today.getFullYear();
    const candidate = new Date(thisYear, mm - 1, dd);
    const valid =
      Number.isFinite(candidate.getTime()) &&
      candidate.getMonth() === mm - 1 &&
      candidate.getDate() === dd;
    if (!valid) return (thisYear % 100) * 10000 + mm * 100 + dd;
    const tomorrow = new Date(today.getTime());
    tomorrow.setDate(tomorrow.getDate() + 1);
    const year = candidate.getTime() > tomorrow.getTime() ? thisYear - 1 : thisYear;
    return (year % 100) * 10000 + mm * 100 + dd;
  }
  return 0;
}

function episodeDateScore(episode: DesktopEpisodeItem, today: Date): number {
  if (typeof episode.mtime === "number" && Number.isFinite(episode.mtime)) return episode.mtime;
  return parseUpdateScore(episode.date ?? null, today);
}

/** `List<EpisodeItem>.sortedWithOrder(order)`. */
export function sortEpisodes(
  list: readonly DesktopEpisodeItem[],
  order: EpisodeSortOrder,
  today: Date = new Date(),
): DesktopEpisodeItem[] {
  const copy = [...list];
  switch (order) {
    case "DEFAULT":
      return copy;
    case "NAME_ASC":
      return copy.sort((a, b) => naturalCompare(a.title, b.title));
    case "NAME_DESC":
      return copy.sort((a, b) => naturalCompare(b.title, a.title));
    case "DATE_DESC":
      return copy.sort((a, b) => {
        const diff = episodeDateScore(b, today) - episodeDateScore(a, today);
        return diff !== 0 ? diff : naturalCompare(b.title, a.title);
      });
    case "DATE_ASC":
      return copy.sort((a, b) => {
        const scoreA = episodeDateScore(a, today);
        const scoreB = episodeDateScore(b, today);
        // Kotlin uses `Long.MAX_VALUE` when a date is unknown, so undated chapters sort last.
        const keyA = scoreA > 0 ? scoreA : Number.MAX_SAFE_INTEGER;
        const keyB = scoreB > 0 ? scoreB : Number.MAX_SAFE_INTEGER;
        const diff = keyA - keyB;
        return diff !== 0 ? diff : naturalCompare(a.title, b.title);
      });
  }
}

// ---------------------------------------------------------------------------------------------
// browse tabs (BrowseTab.forSource / afterSourceChange)
// ---------------------------------------------------------------------------------------------

export const FAVORITE_CATALOG_ID = "FAVORITE";

/** Stable `BrowseTab` identity; also the catalog cache key. */
export function browseTabId(sourceId: string, catalogId: string): string {
  return `${sourceId}:${catalogId}`;
}

/** `BrowseTab.forSource`: the favorite tab sits right after `LATEST` when the source has one. */
export function browseTabsForSource(source: {
  id: string;
  catalogs: readonly { id: string; label: string; paginated: boolean }[];
}): DesktopBrowseTab[] {
  const remotes: DesktopBrowseTab[] = (source.catalogs ?? []).map((catalog) => ({
    kind: "catalog",
    id: browseTabId(source.id, catalog.id),
    sourceId: source.id,
    catalogId: catalog.id,
    label: catalog.label,
    paginated: catalog.paginated,
  }));
  const favorite: DesktopBrowseTab = {
    kind: "favorite",
    id: browseTabId(source.id, FAVORITE_CATALOG_ID),
    sourceId: source.id,
    catalogId: FAVORITE_CATALOG_ID,
    label: "즐겨찾기",
    paginated: false,
  };
  const latestAt = remotes.findIndex(
    (tab) => tab.kind === "catalog" && tab.catalogId.toLowerCase() === "latest",
  );
  return latestAt >= 0
    ? [...remotes.slice(0, latestAt + 1), favorite, ...remotes.slice(latestAt + 1)]
    : [...remotes, favorite];
}

/** `BrowseTab.afterSourceChange`: keep the user's catalog when the new source offers it. */
export function afterSourceChange(
  current: DesktopBrowseTab | null,
  nextTabs: readonly DesktopBrowseTab[],
): DesktopBrowseTab | null {
  if (nextTabs.length === 0) return null;
  if (!current) return nextTabs[0] ?? null;
  if (current.kind === "favorite") {
    return nextTabs.find((tab) => tab.kind === "favorite") ?? nextTabs[0] ?? null;
  }
  return (
    nextTabs.find(
      (tab) => tab.kind === "catalog" && tab.catalogId === current.catalogId,
    ) ??
    nextTabs[0] ??
    null
  );
}

// ---------------------------------------------------------------------------------------------
// versioning & episode total resolution
// ---------------------------------------------------------------------------------------------

/**
 * Version comparison matching `core/src/main/kotlin/sync/AppUpdateChecker.kt#isNewerVersion`.
 */
export function isNewerVersion(
  remoteVersion: string,
  remoteCode: number,
  currentVersion: string,
  currentCode: number,
): boolean {
  if (remoteCode > 0 && currentCode > 0) {
    return remoteCode > currentCode;
  }
  const clean = (v: string) =>
    v
      .replace(/^v/, "")
      .split(".")
      .map((n) => parseInt(n, 10) || 0);
  const remoteParts = clean(remoteVersion);
  const currentParts = clean(currentVersion);
  const maxLen = Math.max(remoteParts.length, currentParts.length);
  for (let i = 0; i < maxLen; i++) {
    const r = remoteParts[i] ?? 0;
    const c = currentParts[i] ?? 0;
    if (r > c) return true;
    if (r < c) return false;
  }
  return false;
}

/** Precedence of the numbers `DesktopStore.totalEpisodesOf` may return. */
export const EPISODE_TOTAL_RANK = { estimate: 0, counted: 1, reported: 2 } as const;
export type EpisodeTotalRank = (typeof EPISODE_TOTAL_RANK)[keyof typeof EPISODE_TOTAL_RANK];

/** Fallback page size of the estimate, for a page the plugin answered with no items at all. */
export const ESTIMATE_PAGE_SIZE = 20;

/**
 * First positive total among the candidates, or `0` when none is known.
 *
 * Callers pass the candidates in authority order — authoritative total, counted sweep, loaded page
 * length — so the header of `views/SeriesPane.svelte` and the subtitle of `ui/TopBar.svelte` can
 * never disagree about the same work.
 */
export function resolveEpisodeTotal(...candidates: (number | null | undefined)[]): number {
  for (const candidate of candidates) {
    if (typeof candidate !== "number" || !Number.isFinite(candidate)) continue;
    const value = Math.trunc(candidate);
    if (value > 0) return value;
  }
  return 0;
}

/** `WorkId.storageKey()` — the key for `readCounts` / `catalogTotals`. */
export function workKey(sourceId: string, toonId: string): string {
  return `${sourceId}:${toonId}`;
}
