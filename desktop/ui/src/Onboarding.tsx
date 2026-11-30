import {useState} from 'react';
import {Button, TextButton, ProgressIndicator} from '@montage-ui/core';
import type {AppState} from './api';
import {Account} from './Account';
import {useSources} from './articlesApi';
import {SourceGrid, TopicChips, toggle} from './SourcePicker';

type Step = 'welcome' | 'sources' | 'topics' | 'login';
const STEPS: Step[] = ['welcome', 'sources', 'topics', 'login'];

/**
 * 첫 실행. 안드로이드 순서(환영 → 매체 → 주제 → 알림 → 로그인 → 오늘의 기사)에서 PC는 알림 단계가 없다(spec "PC 앱").
 * 매체·주제는 하나 이상 골라야 넘어가고, 로그인은 건너뛸 수 있다(설정에서 다시).
 */
export function Onboarding({state, onDone}: {state: AppState; onDone: () => void}) {
  const [step, setStep] = useState<Step>('welcome');
  const [sources, update] = useSources();
  const loggedIn = state.auth.state === 'loggedIn';
  const index = STEPS.indexOf(step);
  const next = () => setStep(STEPS[index + 1]);
  const back = () => setStep(STEPS[index - 1]);
  const selected = sources?.selected ?? [];
  const common = sources?.common ?? [];

  return <div className="onboarding">
    <div className={`onboarding-card ${step === 'sources' ? 'wide' : ''}`}>
      {step !== 'welcome' && <ProgressIndicator percent={((index + 1) / STEPS.length) * 100}/>}
      {step === 'welcome' && <>
        <img src="./gloss.svg" alt="" width={56} height={56}/>
        <h1>영어 기사로 단어 공부</h1>
        <p className="muted">모르는 단어를 누르면 문맥 뜻이 뜨고, 단어장에 넣은 단어는 그 기사 문장으로 복습해요.</p>
        <div className="button-row end"><Button size="large" onClick={next}>시작하기</Button></div>
      </>}

      {step === 'sources' && <>
        <h1>어떤 매체를 읽을까요?</h1>
        <p className="muted">여러 곳을 골라도 좋아요. 언제든 설정에서 바꿀 수 있어요. 구독 매체는 기사를 처음 열 때 앱 안 브라우저에서 한 번 로그인해요.</p>
        {sources && <SourceGrid sources={sources.sources} selected={selected} onToggle={id => update(cur => ({selected: toggle(cur.selected, id)}))}/>}
        <div className="button-row end">
          <TextButton color="assistive" onClick={back}>이전</TextButton>
          <Button size="large" disabled={selected.length === 0} onClick={next}>{selected.length ? `${selected.length}곳 선택 · 다음` : '다음'}</Button>
        </div>
        {selected.length === 0 && <p className="muted small end-note">한 곳 이상 골라 주세요</p>}
      </>}

      {step === 'topics' && <>
        <h1>관심 있는 주제를 골라 주세요</h1>
        <p className="muted">고른 매체의 이 주제 기사 중에서 매일 골라 드려요. 매체마다 다르게 하고 싶으면 설정에서 바꿀 수 있어요.</p>
        {sources && <TopicChips topics={sources.topics} selected={common} onToggle={id => update(cur => ({topics: toggle(cur.common, id)}))}/>}
        <p className="muted small">처음에는 두세 개를 추천해요. 많이 고를수록 고를 기사가 늘어나요.</p>
        <div className="button-row end">
          <TextButton color="assistive" onClick={back}>이전</TextButton>
          <Button size="large" disabled={common.length === 0} onClick={next}>다음</Button>
        </div>
      </>}

      {step === 'login' && <>
        <h1>ChatGPT 계정을 연결해요</h1>
        <p className="muted">단어 뜻과 문장 해설은 AI가 만들어요. AI는 이 PC에서 내 ChatGPT 계정으로 실행돼요.</p>
        <Account state={state}/>
        {!loggedIn && <p className="muted small">로그인하지 않아도 기사는 읽을 수 있어요. 그동안은 미리보기 분석이에요.</p>}
        <div className="button-row end">
          <TextButton color="assistive" onClick={back}>이전</TextButton>
          {loggedIn ? <Button size="large" onClick={onDone}>시작하기</Button> : <TextButton onClick={onDone}>나중에 할게요</TextButton>}
        </div>
      </>}
    </div>
  </div>;
}
