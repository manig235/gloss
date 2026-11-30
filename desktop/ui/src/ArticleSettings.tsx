import {Switch} from '@montage-ui/core';
import {useSources} from './articlesApi';
import {SourceGrid, SourceIcon, TopicChips, toggle} from './SourcePicker';

/**
 * 설정의 기사 부분(안드로이드 설정의 "매체"·"주제" 페이지): 읽을 매체 편집, 공통 주제, 매체별 주제 덮어쓰기.
 * 매체·공통 주제는 하나 이상 남긴다(안드로이드와 같은 규칙).
 */
export function ArticleSettings() {
  const [s, update] = useSources();
  if (!s) return null;
  const selected = s.sources.filter(x => s.selected.includes(x.id));
  return <>
    <section className="settings-section">
      <h2>읽을 매체</h2>
      <p className="muted">오늘의 기사는 고른 매체의 공식 RSS에서 골라요. 구독 매체는 처음 열 때 앱 안 브라우저에서 로그인해요.</p>
      <SourceGrid sources={s.sources} selected={s.selected} onToggle={id => update(cur => {
        const next = toggle(cur.selected, id);
        return next.length ? {selected: next} : null;
      })}/>
      {s.selected.length === 1 && <p className="muted small">한 곳은 남겨 주세요.</p>}
    </section>
    <section className="settings-section">
      <h2>주제</h2>
      <p className="muted">고른 매체 모두에 쓰는 공통 주제예요.</p>
      <TopicChips topics={s.topics} selected={s.common} onToggle={id => update(cur => {
        const next = toggle(cur.common, id);
        return next.length ? {topics: next} : null;
      })}/>
      {selected.length > 0 && <>
        <h3 className="settings-sub">매체별 주제</h3>
        <ul className="override-list">
          {selected.map(src => {
            const own = s.overrides[src.id];
            const custom = !!own;
            const available = src.topics;
            return <li key={src.id} className="override-row">
              <div className="override-head">
                <SourceIcon source={src} size={28}/>
                <span className="name">{src.name}</span>
                <span className="desc">{custom ? '이 매체만 따로' : '공통 주제 따름'}</span>
                <Switch size="small" checked={custom} aria-label={`${src.name} 주제 따로 고르기`} onCheckedChange={on => update(cur => {
                  const start = cur.common.filter(t => available.includes(t));
                  return {override: {sourceId: src.id, topics: on ? (start.length ? start : cur.common) : null}};
                })}/>
              </div>
              {custom && <TopicChips topics={s.topics} available={available} selected={own} onToggle={id => update(cur => {
                const next = toggle(cur.overrides[src.id] ?? [], id);
                return next.length ? {override: {sourceId: src.id, topics: next}} : null;
              })}/>}
            </li>;
          })}
        </ul>
      </>}
    </section>
  </>;
}
