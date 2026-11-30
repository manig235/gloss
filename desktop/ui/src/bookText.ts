// 책 문단 꾸밈 계산(순수 함수 — tests/bookText.test.mjs). 안드로이드 books/bible/BibleDecoration.kt의 PC판.
// 글자(문단 text)는 그대로 두고 그 사이에 절 번호·각주 표시를 끼워 그린다. 누르기·분석은 data-start(글자 위치)를 쓰므로
// 끼운 요소가 글자 위치를 바꾸지 않는다.

/** 성경 문단 extra(BibleBlock JSON): b 블록 번호, k 종류(p q li d pc, 소제목 h), l 소제목 단계, v [[위치, 절]…], c 이어지는 절, in 줄 들여쓰기. */
export type BibleBlock = {block: number; kind: string; level: number | null; verses: [number, number][]; cont: number | null; indents: number[]};

export function parseBlock(extra: string | null | undefined): BibleBlock | null {
  if (!extra) return null;
  try {
    const o = JSON.parse(extra);
    if (typeof o !== 'object' || o === null) return null;
    return {
      block: typeof o.b === 'number' ? o.b : -1,
      kind: typeof o.k === 'string' ? o.k : 'p',
      level: typeof o.l === 'number' ? o.l : null,
      verses: Array.isArray(o.v) ? o.v.filter((p: unknown) => Array.isArray(p) && p.length === 2).map((p: number[]) => [p[0], p[1]] as [number, number]) : [],
      cont: typeof o.c === 'number' ? o.c : null,
      indents: Array.isArray(o.in) ? o.in.filter((n: unknown) => typeof n === 'number') : [],
    };
  } catch { return null; }
}

/** 장 첫 ord = 장 번호(1부터) × 이 값(BibleText.ORD_STRIDE). */
export const ORD_STRIDE = 10000;
export const bibleChapterOf = (ord: number) => Math.floor(ord / ORD_STRIDE);

/** 각주 표시 하나: 글자 [offset] 바로 앞 글자 뒤에 붙는다. */
export type NoteMark = {offset: number; label: string; id: number};

/** 시·목록 한 줄: [start, end) 글자(줄바꿈 글자 제외), 들여쓰기 단계(1, 2, 3=오른쪽). */
export type Line = {start: number; end: number; indent: number};

export type Decoration = {
  kind: string;
  level: number | null;
  /** 글자 위치 → 그 자리에서 시작하는 절 번호(그 글자 앞에 그린다). */
  verses: Map<number, number>;
  /** 글자 위치 → 그 위치 바로 앞에 붙는 각주 표시들(위치 o = 글자 o-1 뒤). */
  notes: Map<number, NoteMark[]>;
  /** 시·목록이면 줄들(아니면 null). */
  lines: Line[] | null;
  /** 잘라 그릴 경계(절·각주·줄). */
  cuts: number[];
};

/** 문단 하나의 꾸밈. [notes]는 이 문단(블록)의 각주(장 안 차례 글자 포함). */
export function decorate(text: string, block: BibleBlock, notes: NoteMark[] = []): Decoration {
  const len = text.length;
  const verses = new Map<number, number>();
  for (const [o, v] of block.verses) if (o >= 0 && o < len) verses.set(o, v);
  const noteMap = new Map<number, NoteMark[]>();
  // 줄바꿈 바로 뒤(시 줄 맨 앞)에는 붙이지 않는다(안드로이드와 같음).
  for (const n of notes) {
    if (n.offset < 1 || n.offset > len || text[n.offset - 1] === '\n') continue;
    noteMap.set(n.offset, [...(noteMap.get(n.offset) ?? []), n]);
  }
  let lines: Line[] | null = null;
  const cuts = new Set<number>([...verses.keys(), ...noteMap.keys()]);
  if (block.kind === 'q' || block.kind === 'li') {
    lines = [];
    let start = 0, i = 0;
    while (start <= len) {
      const nl = text.indexOf('\n', start);
      const end = nl < 0 ? len : nl;
      lines.push({start, end, indent: block.indents[i] ?? 1});
      cuts.add(start); cuts.add(end);
      if (nl < 0) break;
      cuts.add(nl + 1);
      start = nl + 1; i++;
    }
  }
  return {kind: block.kind, level: block.level, verses, notes: noteMap, lines, cuts: [...cuts].filter(c => c >= 0 && c <= len).sort((a, b) => a - b)};
}

/** 문단 위치 [ord]가 든 장 이름(BookUi.labelAt): ord 이하인 마지막 장 첫 ord의 이름. */
export function labelAt(labels: [number, string][], ord: number): string | null {
  let out: string | null = null;
  for (const [o, l] of labels) { if (o <= ord) out = l; else break; }
  return out;
}

/** 단편집 목차 한 줄(안드로이드 BookDetailScreen.tocRows): 편(접고 펴기) 또는 장. */
export type TocRow =
  | {kind: 'part'; key: string; partId: number; title: string; chapters: {index: number; title: string; ready: boolean; read: boolean}[]}
  | {kind: 'chapter'; key: string; index: number; title: string; ready: boolean; read: boolean; indent: boolean};

type Ch = {index: number; title: string; partId: number | null; ready: boolean; read: boolean};

export function tocRows(parts: {id: number; title: string}[], chapters: Ch[], query: string, expanded: Set<number>): TocRow[] {
  const chapter = (c: Ch, indent: boolean): TocRow => ({kind: 'chapter', key: `ch-${c.index}`, index: c.index, title: c.title, ready: c.ready, read: c.read, indent});
  if (!parts.length) return chapters.map(c => chapter(c, false));
  const q = query.trim().toLowerCase();
  const has = (t: string) => t.toLowerCase().includes(q);
  const out: TocRow[] = [];
  // 편 없는 장(서문 등)은 맨 앞에.
  for (const c of chapters) if (c.partId === null && (!q || has(c.title))) out.push(chapter(c, false));
  for (const p of parts) {
    const chs = chapters.filter(c => c.partId === p.id);
    if (!chs.length) continue;
    if (q && !has(p.title) && !chs.some(c => has(c.title))) continue;
    out.push({kind: 'part', key: `part-${p.id}`, partId: p.id, title: p.title, chapters: chs});
    if (chs.length > 1 && (expanded.has(p.id) || q)) for (const c of chs) out.push(chapter(c, true));
  }
  return out;
}
