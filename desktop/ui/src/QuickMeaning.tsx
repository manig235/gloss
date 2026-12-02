import {useState} from 'react';
import {Button, ContentBadge, Loading, Modal, ModalContainer, ModalHeading, Skeleton, TextButton} from '@montage-ui/core';
import {IconPlus, IconRefresh} from '@montage-ui/icon';
import {call, errorText, type AppState, type QuickView} from './api';
import {Account} from './Account';
import {Chips, Speak} from './WordPanel';

/**
 * 뜻 창: 다른 곳(브라우저 확장 "선택한 글 Gloss로 분석" = gloss://text)에서 보낸 단어·짧은 구(4단어까지).
 * 상태는 백엔드의 공유 reader/QuickMeaningSession(QuickHub.kt)이고 셸이 셸 상태(quick)로 넘겨 준다. 모양은 읽기 화면 단어 팝업(WordPanel)과 같다.
 * - 바로: 표제어(활용형이면 원형)·보낸 형태와 형태 이름·발음·품사·사전 한국어 뜻(4개까지). 사전에 없는 말이면 AI가 뜻을 찾는다.
 * - 몇 초 뒤: AI 예문·유의어(불러오는 동안 자리 표시).
 * - 단어장에는 저절로 넣지 않는다: [단어장에 추가] / "단어장에 있어요 · 빼기"(빼기 = 아는 단어, 복습 "알아요"와 같다). 기능어는 뜻만.
 * - 로그인이 필요하면 창에서 바로 로그인한다. 로그인되면 백엔드가 멈춘 단계부터 다시 한다.
 * 새 글이 오면 key가 바뀐다(App이 key로 다시 그린다). 요청에는 key를 붙여 그 사이 바뀐 창에 잘못 넣지 않게 한다.
 */
export function QuickMeaning({q, state}: {q: QuickView; state: AppState}) {
  const [error, setError] = useState<string | null>(null);
  const send = (action: string) => { setError(null); void call(action, {key: q.key}).catch(e => setError(errorText(e))); };
  return <Modal open onOpenChange={v => { if (!v) send('quick.close'); }}>
    <ModalContainer size="large" sx={{padding: '26px', borderRadius: '20px'}}>
      <div className="quick-meaning">
        <div className="word-head">
          <div className="word-title">
            <ModalHeading as="h2" className="word-lemma" sx={{fontFamily: 'var(--serif)', fontSize: '28px', lineHeight: 1.2, fontWeight: 700, margin: 0}}>{q.headword}</ModalHeading>
            <Speak text={q.headword}/>
          </div>
          {(q.pos || q.ipa) && <div className="word-sub">
            {q.pos && <ContentBadge size="xsmall" variant="outlined">{q.pos}</ContentBadge>}
            {q.ipa && <span className="ipa">{q.ipa}</span>}
          </div>}
          {q.inflected && <p className="word-form">보낸 형태: {q.text}{q.form ? ` · ${q.form}` : ''}</p>}
        </div>
        <Meaning q={q} send={send}/>
        <Details q={q}/>
        <AiNotice q={q} state={state} send={send} onError={setError}/>
        {error && <p className="error-text" role="alert">{error}</p>}
        <SaveRow q={q} send={send}/>
      </div>
      <div className="button-row end quick-actions">
        <Button size="small" variant="outlined" color="assistive" onClick={() => send('quick.close')}>닫기</Button>
      </div>
    </ModalContainer>
  </Modal>;
}

/** 뜻: 사전에 있으면 사전 한국어 뜻(4개까지, 첫 뜻을 크게), 없으면 AI가 찾은 뜻. */
function Meaning({q, send}: {q: QuickView; send: (action: string) => void}) {
  const what = q.isPhrase ? '표현' : '말';
  if (!q.ready) return <p className="soft-line"><span className="spin"><Loading size={12} variant="circular"/></span>사전에서 찾고 있어요</p>;
  if (q.senses.length > 0) return <div className="dict-first">{q.senses.map((s, i) =>
    <p key={i} className={i === 0 ? 'dict-main' : 'dict-sense'}>{s.pos && <span className="dict-pos">{s.pos}</span>}{s.ko}</p>)}</div>;
  if (q.info) return <div className="word-details"><span className="label brand">AI가 찾은 뜻</span><p className="meaning">{q.info.meaningKo}</p></div>;
  if (q.ai === 'MEANING') return <p className="soft-line"><span className="spin"><Loading size={14} variant="circular"/></span>사전에 없는 {what}이에요. AI가 뜻을 찾고 있어요 (5~10초)</p>;
  if (q.ai === 'ASK') return <p className="soft-line">사전에 없는 {what}이에요.<TextButton size="small" onClick={() => send('quick.askAi')}>AI로 찾아보기</TextButton></p>;
  // 실패·로그인 필요는 아래 안내(AiNotice).
  return <p className="soft-line">사전에 없는 {what}이에요.</p>;
}

/** AI 예문·유의어(몇 초 뒤). 불러오는 동안은 자리 표시. */
function Details({q}: {q: QuickView}) {
  const info = q.info;
  if (q.detailsLoading && !info?.hasDetails) return <div className="details-skeleton">
    <span className="soft-line"><span className="spin"><Loading size={12} variant="circular"/></span>AI 예문과 유의어를 불러오고 있어요</span>
    <Skeleton variant="text" width="55%"/><Skeleton variant="text" width="85%"/>
  </div>;
  if (!info) return null;
  return <>
    {info.synonyms.length > 0 && <Chips label="유의어" words={info.synonyms}/>}
    {info.antonyms.length > 0 && <Chips label="반의어" words={info.antonyms}/>}
    {info.exampleEn && <blockquote className="example"><p className="example-en">{info.exampleEn}</p>{info.exampleKo && <p className="example-ko">{info.exampleKo}</p>}</blockquote>}
  </>;
}

/** AI 단계가 멈췄을 때: 실패면 다시 시도, 로그인 필요면 이 창에서 로그인(브라우저, 안 되면 기기 코드). 사전 뜻은 그대로 보인다. */
function AiNotice({q, state, send, onError}: {q: QuickView; state: AppState; send: (action: string) => void; onError: (text: string) => void}) {
  const retry = <TextButton size="small" leadingContent={<IconRefresh width={14} height={14}/>} onClick={() => send('quick.retry')}>다시 시도</TextButton>;
  if (q.ai === 'FAILED') return <p className="soft-line">{q.error ?? 'AI가 답하지 못했어요.'}{retry}</p>;
  if (!q.needsLogin) return null;
  const a = state.auth;
  if (a.state === 'inProgress') return <div className="quick-login"><Account state={state}/></div>;
  return <div className="quick-login">
    <p className="soft-line">{q.error ?? 'ChatGPT 로그인이 필요해요.'} {q.info ? '로그인하면 AI 예문과 유의어도 보여 드려요.' : '로그인하면 AI가 뜻을 찾아 드려요.'}</p>
    {a.state === 'error' && <p className="error-text">{a.message}</p>}
    {a.state === 'loggedIn' ? retry
      : <Button size="small" variant="outlined" color="assistive" onClick={() => void call('auth.login', {device: false}).catch(e => onError(errorText(e)))}>ChatGPT 로그인</Button>}
  </div>;
}

/** 단어장: 저절로 넣지 않는다. 사전에 없는 말은 AI가 뜻을 찾는 중에도 눌러 둘 수 있다(뜻이 오면 넣는다). */
function SaveRow({q, send}: {q: QuickView; send: (action: string) => void}) {
  if (!q.ready) return null;
  if (q.save === 'Skipped') return <div className="save-row"><span>아주 흔한 단어라 단어장에는 넣지 않아요.</span></div>;
  if (q.canRemove) return <div className="save-row">
    <span>{q.save === 'Created' ? '단어장에 추가했어요.' : '단어장에 있어요.'}</span>
    <Button size="small" variant="outlined" color="assistive" onClick={() => send('quick.remove')}>빼기</Button>
  </div>;
  if (q.addRequested) return <div className="save-row"><span>뜻을 찾는 대로 단어장에 추가할게요.</span></div>;
  if (q.canAdd) return <div className="save-row">
    <span>모르는 단어면 단어장에 추가하세요. 복습 때 나와요.</span>
    <Button size="small" leadingContent={<IconPlus width={16} height={16}/>} onClick={() => send('quick.add')}>단어장에 추가</Button>
  </div>;
  if (q.save === null) return <div className="save-row"><span>단어장을 확인하는 중…</span></div>;
  return null;
}
