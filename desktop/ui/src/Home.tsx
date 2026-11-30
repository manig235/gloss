import {useEffect, useState} from 'react';
import {Button, SegmentedControl, SegmentedControlItem, SectionMessage, Loading} from '@montage-ui/core';
import {IconChevronRight} from '@montage-ui/icon';
import {call, errorText, type AppState, type ArticleSummary} from './api';
import type {Route} from './App';

type HomeData = {due: number; vocab: number; articles: ArticleSummary[]};

/** 홈: 위에 [기사 | 책] 전환(안드로이드와 같은 Segmented), 복습 수, 기사 목록. */
export function Home({state, go}: {state: AppState; go: (r: Route) => void}) {
  const [data, setData] = useState<HomeData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [opening, setOpening] = useState(false);
  const tab = state.settings.homeTab === 1 ? 'books' : 'articles';
  useEffect(() => { void call<HomeData>('home').then(setData).catch(e => setError(errorText(e))); }, [state.counts.due, state.counts.vocab]);

  async function openSample() {
    setOpening(true);
    try { const {id} = await call<{id: number}>('articles.sample'); go({name: 'reader', articleId: id}); }
    catch (e) { setError(errorText(e)); }
    finally { setOpening(false); }
  }

  return <div className="page home">
    <header className="page-header">
      <h1>오늘</h1>
      <SegmentedControl size="medium" value={tab} onValueChange={v => void call('settings.set', {settings: {homeTab: v === 'books' ? 1 : 0}})} sx={{width: '220px'}}>
        <SegmentedControlItem value="articles">기사</SegmentedControlItem>
        <SegmentedControlItem value="books">책</SegmentedControlItem>
      </SegmentedControl>
    </header>

    {state.counts.due > 0 && <section className="review-callout">
      <div><strong>복습할 단어 {state.counts.due}개</strong><span>기사에서 만난 문장으로 떠올려 봐요.</span></div>
      <Button size="medium" onClick={() => go({name: 'review'})}>복습하기</Button>
    </section>}

    {state.auth.state !== 'loggedIn' && <SectionMessage variant="info" sx={{marginBottom: '20px'}}
      description="지금은 미리보기 분석이에요. ChatGPT로 로그인하면 문맥 뜻·문장 해설을 실제 AI가 만들어요."
      trailingButton={<Button size="small" variant="outlined" color="assistive" onClick={() => go({name: 'settings'})}>로그인</Button>}>
      ChatGPT 로그인 전
    </SectionMessage>}

    {error && <p className="error-text" role="alert">{error}</p>}

    {tab === 'articles' ? <>
      <section className="home-section">
        <h2>오늘의 기사</h2>
        {/* 기사 담당: 매체·RSS(오늘의 기사 대표 1편 + 후보)와 앱 안 브라우저 열기를 여기에 붙인다(desktop/HANDOFF.md). */}
        <div className="placeholder-card">
          <p>매체를 고르면 매일 아침 기사가 여기에 와요. PC에서는 다음 업데이트에서 열려요.</p>
        </div>
      </section>
      <section className="home-section">
        <h2>읽은 기사</h2>
        <ul className="article-list">
          {!data && !error && <li className="row-loading"><span className="spin"><Loading size={18} variant="circular"/></span></li>}
          {data?.articles.map(a => <li key={a.id}>
            <button className="article-row" onClick={() => go({name: 'reader', articleId: a.id})}>
              <span className="article-source">{a.sourceName}</span>
              <span className="article-title">{a.title}</span>
              <IconChevronRight width={18} height={18} className="chevron"/>
            </button>
          </li>)}
          {data && !data.articles.some(a => a.url.startsWith('https://gloss.sample/')) && <li>
            <button className="article-row sample" disabled={opening} onClick={() => void openSample()}>
              <span className="article-source">샘플</span>
              <span className="article-title">샘플 기사로 단어 누르기를 해 보세요</span>
              {opening ? <span className="spin"><Loading size={16} variant="circular"/></span> : <IconChevronRight width={18} height={18} className="chevron"/>}
            </button>
          </li>}
        </ul>
      </section>
    </> : <section className="home-section">
      {/* 책 담당: 이어 읽기 카드 → 소설 서재 → 성경(안드로이드 books/BooksHome.kt) 자리. */}
      <h2>책</h2>
      <div className="placeholder-card"><p>소설(Standard Ebooks)과 성경(BSB)은 다음 업데이트에서 PC에도 열려요.</p></div>
    </section>}
  </div>;
}
