import {Button, ContentBadge, IconButton, Loading, Skeleton, TextButton, Chip} from '@montage-ui/core';
import {IconClose, IconPlay, IconPlus, IconRefresh} from '@montage-ui/icon';
import type {PopupView, WordView} from './api';
import {LoginNeeded} from './Reader';

/**
 * 단어·문장 팝업(안드로이드 reader/ReaderSheet와 같은 내용과 순서). 넓은 창에서는 본문 오른쪽, 좁으면 아래에서 올라온다.
 * 자동 저장하지 않는다: "단어장에 추가"를 눌러야 저장, 저장된 단어는 "단어장에서 빼기".
 */
export function WordPanel({popup, send, onLogin}: {popup: PopupView; send: (action: string, params?: Record<string, unknown>) => void; onLogin: () => void}) {
  return <aside className="word-panel" aria-label={popup.kind === 'word' ? '단어 해설' : '문장 해설'}>
    <div className="panel-close"><IconButton aria-label="닫기" onClick={() => send('reader.closePopup')}><IconClose width={20} height={20}/></IconButton></div>
    <div className="panel-scroll">
      {popup.kind === 'word' && popup.word && <>
        <WordSection w={popup.word} send={send} onLogin={onLogin}/>
        <hr className="panel-divider"/>
      </>}
      <SentenceSection popup={popup} send={send}/>
    </div>
  </aside>;
}

const SAVE_TEXT: Record<string, string> = {
  NotSaved: '모르는 단어면 단어장에 추가하세요. 복습 때 이 문장으로 나와요.',
  Created: '단어장에 추가했어요. 복습 때 이 문장으로 나와요.',
  Existing: '이미 단어장에 있는 단어예요.',
  Reencountered: '다시 만난 단어예요. 복습을 앞당겼어요.',
  Skipped: '아주 흔한 단어라 단어장에는 넣지 않아요.',
};

function WordSection({w, send, onLogin}: {w: WordView; send: (a: string) => void; onLogin: () => void}) {
  const info = w.info;
  return <section className="word-section">
    <div className="word-head">
      <div className="word-title">
        <h2 className="word-lemma">{w.lemma}</h2>
        <Speak text={w.lemma}/>
      </div>
      {(w.pos || w.ipa) && <div className="word-sub">
        {w.pos && <ContentBadge size="xsmall" variant="outlined">{w.pos}</ContentBadge>}
        {w.ipa && <span className="ipa">{w.ipa}</span>}
      </div>}
      {w.form !== null && <p className="word-form">기사에서: {w.surface}{w.form ? ` · ${w.form}` : ''}</p>}
    </div>

    {info ? <WordDetails w={w}/> : w.dict ? <>
      <DictMeaning senses={w.dict.senses}/>
      {w.error ? <p className="soft-line">{w.error}{w.needsLogin ? <LoginNeeded onLogin={onLogin}/> : <TextButton size="small" leadingContent={<IconRefresh width={14} height={14}/>} onClick={() => send('reader.retryPopup')}>다시 시도</TextButton>}</p>
        : <p className="soft-line"><span className="spin"><Loading size={12} variant="circular"/></span>이 문장에서의 뜻을 찾고 있어요</p>}
    </> : w.error ? <p className="error-line">{w.error}{w.needsLogin ? <LoginNeeded onLogin={onLogin}/> : <TextButton size="medium" leadingContent={<IconRefresh width={16} height={16}/>} onClick={() => send('reader.retryPopup')}>다시 시도</TextButton>}</p>
      : <p className="soft-line"><span className="spin"><Loading size={14} variant="circular"/></span>{w.isPhrase ? '숙어 뜻을 찾고 있어요' : '뜻을 찾고 있어요'} (5~10초)</p>}

    {(info || w.save || w.canAdd || w.addRequested) && <div className="save-row">
      <span>{w.save ? SAVE_TEXT[w.save] : w.addRequested ? '뜻을 찾는 대로 단어장에 추가할게요.' : w.canAdd ? SAVE_TEXT.NotSaved : '단어장을 확인하는 중…'}</span>
      {w.canAdd && <Button size="small" leadingContent={<IconPlus width={16} height={16}/>} onClick={() => send('reader.add')}>단어장에 추가</Button>}
      {(w.save === 'Created' || w.save === 'Existing' || w.save === 'Reencountered') && <Button size="small" variant="outlined" color="assistive" onClick={() => send('reader.remove')}>단어장에서 빼기</Button>}
    </div>}
  </section>;
}

function WordDetails({w}: {w: WordView}) {
  const info = w.info!;
  const senses = (w.dict?.senses ?? []).filter(s => s.ko.trim() !== info.meaningKo.trim());
  return <div className="word-details">
    <span className="label brand">이 문장에서</span>
    <p className="meaning">{info.meaningKo}</p>
    {senses.length > 0 && <div className="dict-block"><span className="label">사전</span>{senses.slice(0, 3).map((s, i) => <p key={i} className="dict-sense">{s.pos && <span className="dict-pos">{s.pos}</span>}{s.ko}</p>)}</div>}
    {w.detailsLoading && !info.hasDetails ? <div className="details-skeleton"><Skeleton variant="text" width="55%"/><Skeleton variant="text" width="85%"/><Skeleton variant="text" width="60%"/></div> : <>
      {info.synonyms.length > 0 && <Chips label="유의어" words={info.synonyms}/>}
      {info.antonyms.length > 0 && <Chips label="반의어" words={info.antonyms}/>}
      {info.exampleEn && <blockquote className="example"><p className="example-en">{info.exampleEn}</p>{info.exampleKo && <p className="example-ko">{info.exampleKo}</p>}</blockquote>}
    </>}
  </div>;
}

/** 유의어·반의어 칩(뜻 창 QuickMeaning도 쓴다). */
export function Chips({label, words}: {label: string; words: string[]}) {
  return <div className="chips"><span className="chips-label">{label}</span>{words.map(x => <Chip key={x} size="small" variant="outlined" disableInteraction>{x}</Chip>)}</div>;
}

function DictMeaning({senses}: {senses: {pos: string | null; ko: string}[]}) {
  return <div className="dict-first">{senses.slice(0, 3).map((s, i) => <p key={i} className={i === 0 ? 'dict-main' : 'dict-sense'}>{s.pos && <span className="dict-pos">{s.pos}</span>}{s.ko}</p>)}</div>;
}

function SentenceSection({popup, send}: {popup: PopupView; send: (a: string) => void}) {
  const s = popup.sentence;
  const hl = popup.kind === 'word' ? [popup.highlight[0] - s.start, popup.highlight[1] - s.start] : null;
  const text = hl && hl[0] >= 0 && hl[1] <= s.text.length
    ? <>{s.text.slice(0, hl[0])}<mark>{s.text.slice(hl[0], hl[1])}</mark>{s.text.slice(hl[1])}</>
    : s.text;
  return <section className={`sentence-section ${popup.kind === 'sentence' ? 'prominent' : ''}`}>
    <span className="label">문장 해설</span>
    <p className="sentence-en">{text}</p>
    {s.translation && <p className="sentence-ko">{s.translation}</p>}
    {s.explanation ? <p className="sentence-explain">{s.explanation}</p>
      : s.loading ? <div className="details-skeleton"><span className="soft-line"><span className="spin"><Loading size={12} variant="circular"/></span>구조 해설을 만들고 있어요</span><Skeleton variant="text" width="90%"/><Skeleton variant="text" width="70%"/></div>
      : s.error ? <p className="soft-line">{s.error}<TextButton size="small" onClick={() => send('reader.retryExplain')}>다시 시도</TextButton></p> : null}
  </section>;
}

/** 발음 듣기(시스템 음성, 영어). 음성이 없는 PC에서는 아무 일도 하지 않는다. 뜻 창(QuickMeaning)도 쓴다. */
export function Speak({text}: {text: string}) {
  if (!('speechSynthesis' in window)) return null;
  return <IconButton aria-label="발음 듣기" size="small" onClick={() => {
    const u = new SpeechSynthesisUtterance(text); u.lang = 'en-US'; speechSynthesis.cancel(); speechSynthesis.speak(u);
  }}><IconPlay width={18} height={18}/></IconButton>;
}
