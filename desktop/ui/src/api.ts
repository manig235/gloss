// UI ↔ Electron 셸 ↔ JVM 백엔드(stdio JSON) 사이의 얇은 창구와 공유 타입.
import {useEffect, useState} from 'react';

export type AuthState =
  | {state: 'loggedOut'}
  | {state: 'inProgress'; url: string | null; code: string | null}
  | {state: 'loggedIn'; email: string | null; plan: string | null}
  | {state: 'error'; message: string};

export type AppState = {
  version: string;
  platform: string;
  codex: {available: boolean; phase: string; detail: string | null};
  analyzer: 'codex' | 'offline';
  auth: AuthState;
  settings: {model: string | null; homeTab: number; onboardingDone: boolean; skipTopN: number; showBibleNotes: boolean; autoAdd: boolean; newPerDay: number};
  counts: {due: number; vocab: number};
};

export type UpdateInfo = {version: string; url: string; releaseUrl: string; text: string; notes: string};
/** gloss:// 링크로 받아 확인을 기다리는 것(브라우저 확장 "Gloss로 분석"·"Gloss로 열기"). */
export type InboundLink = {kind: 'text'; text: string; cut?: boolean} | {kind: 'open'; url: string};

export type ShellState = {
  error: string | null;
  version: string;
  update: {available: UpdateInfo | null; checking: boolean; error: string | null} | null;
  inbound?: InboundLink | null;
  /** 뜻 창(다른 곳에서 보낸 단어·짧은 구). 셸이 백엔드 "quick.state" 알림의 마지막 값을 들고 있다. */
  quick?: QuickView | null;
};

/**
 * 뜻 창 상태(공유 reader/QuickMeaningSession의 QuickMeaningUi.toJson). 표시용 값(표제어·형태·버튼)은 백엔드가 계산해 안드로이드와 같다.
 * ai: IDLE 사전 읽는 중 · ASK 복사한 글이 사전에 없음(PC는 안 씀) · MEANING AI가 뜻을 찾는 중 · DETAILS 예문·유의어를 불러오는 중 ·
 * DONE · NEEDS_LOGIN · FAILED(error). save: null 확인 중 · NotSaved · Created · Existing · Skipped(기능어).
 */
export type QuickView = {
  key: number; text: string; source: 'SENT' | 'COPIED'; ready: boolean; inDictionary: boolean; isPhrase: boolean;
  headword: string; ipa: string | null; pos: string | null; inflected: boolean; form: string | null;
  senses: {pos: string | null; ko: string}[]; info: WordInfo | null;
  ai: 'IDLE' | 'ASK' | 'MEANING' | 'DETAILS' | 'DONE' | 'NEEDS_LOGIN' | 'FAILED'; error: string | null; needsLogin: boolean; detailsLoading: boolean;
  save: 'NotSaved' | 'Created' | 'Existing' | 'Skipped' | null; canAdd: boolean; canRemove: boolean; addRequested: boolean;
};

export type ArticleSummary = {id: number; title: string; url: string; sourceId: string; sourceName: string; byline: string | null; publishedAt: number | null; fetchedAt: number; readAt: number | null; paragraphs: number};

export type ParagraphView = {index: number; text: string; state: string; heading: boolean; tokens: number[]; deck: number[]; markers: number[]; extra: string | null};
export type ReaderView = {head: {title: string; sourceName: string; meta: string | null}; article: {id: number; url: string | null; title: string} | null; book: BookUiView | null; paragraphs: ParagraphView[]};

// ── 책(DesktopBooks.kt) ──
/** 읽기 화면의 책 덧붙임(공유 BookUi). ord = 책 전체 문단 번호(= ParagraphView.index). */
export type BookUiView = {
  slug: string; source: string; title: string; author: string | null; bible: string | null;
  mode: 'chapter' | 'continuous'; chapter: number | null; chapterLabel: string | null;
  prev: number | null; next: {index: number; ready: boolean} | null;
  heads: {ord: number; part: string | null; chapter: string | null}[];
  labels: [number, string][];
  moreBelow: boolean; atStart: boolean; waiting: boolean; attribution: string | null;
};
export type BookState = 'NONE' | 'DOWNLOADING' | 'IMPORTING' | 'READY' | 'FAILED';
export type BookRow = {id: number; slug: string; title: string; author: string | null; state: BookState; progress: number; error: string | null; wordCount: number; opened: boolean; mode: 'chapter' | 'continuous'; posChapter: number};
export type ShelfItem = {slug: string; title: string; author: string; level: number; levelLabel: string; pageUrl: string; book: BookRow | null; status: string | null};
export type BooksHomeView = {continue: {slug: string; title: string; chapterTitle: string | null; bible: boolean} | null; mine: ShelfItem[]; available: ShelfItem[]};
export type BookChapterRow = {index: number; title: string; partId: number | null; ready: boolean; read: boolean; words: number};
export type BookDetailView = {slug: string; title: string; author: string | null; level: number | null; levelLabel: string | null; pageUrl: string | null; inCatalog: boolean; book: BookRow | null; status: string | null; parts: {id: number; title: string}[]; chapters: BookChapterRow[]};
export type BibleHomeView = {attribution: string; books: {code: string; slug: string; en: string; ko: string; ot: boolean; chapters: number; chapterWord: string; pos: number | null}[]; last: {slug: string; ot: boolean; label: string} | null};
export type BibleBookView = {code: string; slug: string; en: string; ko: string; chapterWord: string; chapterCount: number; started: boolean; pos: number; chapters: {index: number; read: boolean}[]};
export type BibleRefView = {code: string; chapter: number; verse: number | null};
export type BibleNoteView = {block: number; offset: number; label: string; fr: string; segs: {kind: string; text: string; ref: BibleRefView | null}[]};

export type WordInfo = {surface: string; lemma: string; isPhrase: boolean; meaningKo: string; pos: string | null; ipa: string | null; synonyms: string[]; antonyms: string[]; exampleEn: string | null; exampleKo: string | null; hasDetails: boolean};
export type SaveStatus = 'NotSaved' | 'Created' | 'Existing' | 'Reencountered' | 'Skipped';
export type WordView = {
  surface: string; lemma: string; isPhrase: boolean; ipa: string | null; pos: string | null; form: string | null;
  info: WordInfo | null; dict: {headword: string; senses: {pos: string | null; ko: string}[]} | null;
  preAnalyzed: boolean; error: string | null; needsLogin: boolean; save: SaveStatus | null; canAdd: boolean; addRequested: boolean; detailsLoading: boolean;
};
export type PopupView = {
  key: number; kind: 'word' | 'sentence'; paragraph: number; highlight: [number, number];
  sentence: {start: number; end: number; text: string; translation: string | null; explanation: string | null; loading: boolean; error: string | null};
  word?: WordView;
};

export type CardView = {
  id: number; answer: string; lemma: string; isPhrase: boolean; meaningKo: string; pos: string | null; ipa: string | null;
  synonyms: string[]; antonyms: string[]; sentence: string; answerStart: number; answerEnd: number; form: string | null;
  source: string | null; url: string | null; book: {slug: string; chapter: number; paragraph: number; verse: number | null} | null; createdAt: number; due: number; dueText: string; isDue: boolean; state: string; reps: number;
  /** 읽은 문단에서 앱이 자동으로 넣은 단어. */
  auto: boolean;
};

export type ReviewQuestion = {id: number; before: string; after: string; meaning: string; pos: string | null; form: string | null; source: string | null; targets: string[]; lengths: number[]; first: string};
export type ReviewState = {
  phase: 'idle' | 'empty' | 'asking' | 'feedback' | 'summary';
  total: number; done: number; hintUsed: boolean;
  empty?: {hasCards: boolean; nextDue: number | null; nextDueText: string | null; nextDueCount: number; newWaiting: number};
  card?: ReviewQuestion;
  result?: {typed: string; answer: string; outcome: 'CORRECT' | 'TYPO' | 'WRONG'; rating: string; correct: boolean; nextDueText: string};
  summary?: {reviewed: number; firstTryCorrect: number; known: number; nextDueText: string | null; attempts: {answer: string; meaning: string; typed: string; outcome: string; rating: string}[]};
  /** "알아요"로 방금 뺀 단어(되돌리기 안내용). */
  knownLemma?: string;
};

type Bridge = {
  call: (action: string, params?: Record<string, unknown>) => Promise<unknown>;
  control: (action: string, value?: unknown) => Promise<unknown>;
  getShell: () => Promise<ShellState>;
  onEvent: (callback: (name: string, data: unknown) => void) => () => void;
  onShell: (callback: (state: ShellState) => void) => () => void;
};

declare global { interface Window { gloss?: Bridge } }

function bridge(): Bridge {
  if (!window.gloss) throw new Error('데스크톱 앱에서 실행해 주세요.');
  return window.gloss;
}

export function call<T = unknown>(action: string, params: Record<string, unknown> = {}): Promise<T> {
  return bridge().call(action, params) as Promise<T>;
}

export function control<T = unknown>(action: string, value?: unknown): Promise<T> {
  return bridge().control(action, value) as Promise<T>;
}

/** 백엔드 알림 구독. */
export function useBackendEvent(name: string, handler: (data: any) => void, deps: unknown[] = []) {
  useEffect(() => {
    if (!window.gloss) return;
    return window.gloss.onEvent((n, data) => { if (n === name) handler(data); });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
}

/** 앱 상태(로그인·설정·복습 수): 처음엔 요청, 이후엔 "state" 알림으로 갱신. */
export function useAppState(): AppState | null {
  const [state, setState] = useState<AppState | null>(null);
  useEffect(() => {
    if (!window.gloss) return;
    const stop = window.gloss.onEvent((n, data) => { if (n === 'state') setState(data as AppState); });
    void call<AppState>('app.state').then(setState).catch(() => {});
    return stop;
  }, []);
  return state;
}

export function useShellState(): ShellState {
  const [state, setState] = useState<ShellState>({error: null, version: '', update: null});
  useEffect(() => {
    if (!window.gloss) { setState(s => ({...s, error: '데스크톱 앱에서 실행해 주세요.'})); return; }
    const stop = window.gloss.onShell(setState);
    void window.gloss.getShell().then(setState).catch(() => {});
    return stop;
  }, []);
  return state;
}

export function errorText(e: unknown): string {
  const raw = e instanceof Error ? e.message : String(e);
  // Electron은 "Error invoking remote method 'call': Error: …" 형태로 감싼다.
  return raw.replace(/^Error invoking remote method '[^']+': (Error: )?/, '');
}
