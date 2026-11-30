// 복습 단어별 입력칸 규칙. 안드로이드 review/WordSlots.kt·AnswerCheck.normalize와 같은 동작(tests/wordSlots.test.mjs가 같은 사례로 확인).
// 채점 자체는 백엔드(AnswerCheck)가 한다. 여기는 칸 나누기·자동 넘김만.

const WS = /[\s   ]+/;
const SPACE = /[\s   ]/;

/** AnswerCheck.normalize: NFC, 둥근 따옴표·여러 대시를 한 가지로, 공백 정리, 소문자. */
export function normalize(s: string): string {
  let out = '';
  for (const ch of s.normalize('NFC')) {
    if ('‘’‛′ʼ`´'.includes(ch)) out += "'";
    else if ('“”‟″'.includes(ch)) out += '"';
    else if ('‐‑‒–—―−﹣－'.includes(ch)) out += '-';
    else if ('     '.includes(ch)) out += ' ';
    else out += ch;
  }
  return out.trim().replace(/\s+/g, ' ').toLowerCase();
}

/** 정답 → 칸별 단어(공백으로만 나눈다; 하이픈·아포스트로피는 한 칸). */
export function split(answer: string): string[] {
  const parts = answer.trim().split(WS).filter(p => p.length > 0);
  return parts.length ? parts : [answer.trim()];
}

/** 칸들 → 채점용 한 줄. */
export function join(slots: string[]): string {
  return slots.map(s => s.trim()).filter(s => s.length > 0).join(' ');
}

export function isWordCorrect(typed: string, target: string): boolean {
  const t = normalize(typed);
  return t.length > 0 && t === normalize(target);
}

export type Edit = {slots: string[]; focus: number};

/** [index] 칸이 newText로 바뀜: 공백은 버리고(다음 칸 신호), 맞힌 칸은 다음 칸으로. */
export function edit(slots: string[], index: number, newText: string, targets: string[]): Edit {
  const out = [...slots];
  const last = out.length - 1;
  const old = out[index];
  if (!SPACE.test(newText)) {
    out[index] = newText;
    const advance = newText.length > old.length && index < last && isWordCorrect(newText, targets[index] ?? '');
    return {slots: out, focus: advance ? index + 1 : index};
  }
  const parts = newText.split(WS);
  out[index] = parts[0];
  const rest = parts.slice(1).filter(p => p.length > 0);
  let j = index;
  for (const token of rest) {
    if (j < last) { j++; out[j] = token; } else out[j] = out[j] + token;
  }
  const focus = rest.length > 0 ? j : (out[index].length > 0 && index < last ? index + 1 : index);
  return {slots: out, focus};
}

/** 빈 칸에서 지우기: 앞 칸으로. */
export function backspaceTarget(slots: string[], index: number): number {
  return index > 0 && slots[index].length === 0 ? index - 1 : index;
}
