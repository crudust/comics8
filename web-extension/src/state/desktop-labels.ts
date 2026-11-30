/**
 * Source kind classification and UI settings copy helpers ported from
 * `com.comics8.core.source.SourceType` and `com.comics8.core.i18n.I18nExtensions.kt`.
 */

import {
  LOCAL_SOURCE,
  type AppLanguage,
  type ReadDirection,
  type SettingsCategory,
  type SplitMode,
  type ViewMode,
} from "./desktop-types";

/**
 * `com.comics8.core.source.SourceType`, narrowed to what the web shell can actually meet.
 *
 * `SourceSummary` carries no type, so the classification is the one `SourceTitleDropdown.svelte`
 * already uses: `local` is the local library, `network-…` is a network library and everything else
 * is a JS plugin (`WorkId.LOCAL_SOURCE` / `NetworkLibrarySource.idPrefix`).
 */
export type SourceKind = "LOCAL" | "WEBDAV" | "JS";

/** `ComicSource.resolveSourceType()`. */
export function resolveSourceKind(sourceId: string): SourceKind {
  if (sourceId === LOCAL_SOURCE) return "LOCAL";
  if (sourceId.startsWith("network-")) {
    return "WEBDAV";
  }
  return "JS";
}

/** `SourceType.isStorage` — the two storage sections of `SourceManagerPane` (`local`/WebDAV). */
export function isStorageSource(sourceId: string): boolean {
  const kind = resolveSourceKind(sourceId);
  return kind === "LOCAL" || kind === "WEBDAV";
}

/** `ComicSource.displayTitle(strings)` for the local library (`strings.labelSourceLocal`). */
export function sourceDisplayTitle(source: { id: string; displayName: string }): string {
  return source.id === LOCAL_SOURCE && source.displayName.trim() === ""
    ? "로컬 저장소"
    : source.displayName;
}

/** `SourceType.displayLabel(strings)` — the subtitle of an online / JS source row. */
export function sourceKindLabel(kind: SourceKind): string {
  switch (kind) {
    case "LOCAL":
      return "로컬 저장소";
    case "WEBDAV":
      return "WebDAV 클라우드";
    default:
      return "JS 확장 스크립트";
  }
}

// ---------------------------------------------------------------------------------------------
// settings labels (`com.comics8.core.i18n.I18nExtensions.kt` + `AppLanguage.kt`)
// ---------------------------------------------------------------------------------------------

/** `SettingsPane`'s `titleText` — the hub title (`strings.navSettings`) or the category title. */
export function settingsTitleFor(category: SettingsCategory | null): string {
  switch (category) {
    case "GENERAL":
      return "일반";
    case "READER":
      return "뷰어 기본 설정";
    case "SYNC_BACKUP":
      return "동기화 및 백업";
    case "NETWORK_DOWNLOAD":
      return "네트워크 설정";
    case "ABOUT":
      return "앱 정보 및 기타";
    default:
      return "설정";
  }
}

/** `AppLanguage.nativeName`, with `strings.langAuto` standing in for `AUTO`. */
export function appLanguageLabel(language: AppLanguage): string {
  switch (language) {
    case "AUTO":
      return "자동 (Auto)";
    case "KO":
      return "한국어";
    case "EN":
      return "English";
    case "JA":
      return "日本語";
    case "ZH_CN":
      return "简体中文";
    case "ZH_TW":
      return "繁體中文";
  }
}

/**
 * `AppLanguage.resolve(selected, systemLocaleTag)` — `AUTO` follows the platform locale.
 *
 * The Kotlin fallback for an unknown tag is `KO`, which is kept here so both clients agree.
 */
export function resolveAppLanguage(
  selected: AppLanguage,
  systemLocaleTag: string = defaultLocaleTag(),
): AppLanguage {
  if (selected !== "AUTO") return selected;
  const tag = systemLocaleTag.toLowerCase();
  if (tag.startsWith("ko")) return "KO";
  if (tag.startsWith("ja")) return "JA";
  if (tag.startsWith("zh")) {
    return tag.includes("tw") || tag.includes("hk") || tag.includes("mo") || tag.includes("hant")
      ? "ZH_TW"
      : "ZH_CN";
  }
  if (tag.startsWith("en")) return "EN";
  return "KO";
}

function defaultLocaleTag(): string {
  try {
    return Intl.DateTimeFormat().resolvedOptions().locale ?? "ko";
  } catch {
    return "ko";
  }
}

/** `ViewMode.displayLabel(strings)`. */
export function viewModeLabel(mode: ViewMode): string {
  switch (mode) {
    case "SCROLL":
      return "세로 스크롤";
    case "PAGE":
      return "단면 보기";
    default:
      return "양면 분할";
  }
}

/** `ViewMode.displayShortLabel(strings)` — the top bar chip / hub summary. */
export function viewModeShortLabel(mode: ViewMode): string {
  switch (mode) {
    case "SCROLL":
      return "스크롤";
    case "PAGE":
      return "단면";
    default:
      return "양면";
  }
}

/** `ViewMode.displayDescription(strings)`. */
export function viewModeDescription(mode: ViewMode): string {
  switch (mode) {
    case "SCROLL":
      return "세로로 연속 스크롤하며 읽기";
    case "PAGE":
      return "화면에 한 장씩 넘겨보기";
    default:
      return "화면에 두 장을 좌우로 펼쳐보기";
  }
}

/** `ReadDirection.displayLabel(strings)`. */
export function readDirectionLabel(direction: ReadDirection): string {
  return direction === "RIGHT_TO_LEFT"
    ? "오른쪽 → 왼쪽 (만화)"
    : "왼쪽 → 오른쪽 (일반)";
}

/** `ReadDirection.displayShortLabel(strings)`. */
export function readDirectionShortLabel(direction: ReadDirection): string {
  return direction === "RIGHT_TO_LEFT" ? "우→좌" : "좌→우";
}

/** `ReadDirection.displayDescription(strings)`. */
export function readDirectionDescription(direction: ReadDirection): string {
  return direction === "RIGHT_TO_LEFT"
    ? "우측에서 좌측으로 넘김 (일본 만화 등)"
    : "좌측에서 우측으로 넘김 (웹툰/일반 서적)";
}

/** `ReaderSettingsPane`'s split-mode copy (the Kotlin pane hard-codes these two pairs). */
export function splitModeLabel(mode: SplitMode): string {
  return mode === "FIT" ? "화면 맞춤 (Fit)" : "2장 분할 (Slice)";
}

export function splitModeDescription(mode: SplitMode): string {
  return mode === "FIT"
    ? "와이드 2페이지 펼침 이미지를 화면 비율에 맞춰 한 번에 표시합니다."
    : "와이드 2페이지 펼침 이미지를 좌/우 페이지로 분할하여 순서대로 표시합니다.";
}
