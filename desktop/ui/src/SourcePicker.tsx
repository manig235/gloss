import {Chip, ContentBadge} from '@montage-ui/core';
import {IconCheck, IconCheckThick} from '@montage-ui/icon';
import {useFavicon, type SourceInfo, type TopicInfo} from './articlesApi';
import './articles.css';

/** 매체 아이콘: 실행 시 그 매체 사이트에서 받은 파비콘(공식 로고를 앱에 넣지 않음), 없으면 첫 글자. */
export function SourceIcon({source, size = 36}: {source: Pick<SourceInfo, 'id' | 'initial'>; size?: number}) {
  const data = useFavicon(source.id);
  return <span className="source-icon" style={{width: size, height: size, borderRadius: size * 0.28, fontSize: size * 0.44}} aria-hidden>
    {data ? <img src={data} alt="" width={size} height={size}/> : source.initial}
  </span>;
}

/** 매체 격자(안드로이드 Pickers.SourceGrid): 누르면 선택/해제, 유료는 "구독 필요", 고른 매체의 안내(NYT 서울대 패스 등)는 격자 아래. */
export function SourceGrid({sources, selected, onToggle}: {sources: SourceInfo[]; selected: string[]; onToggle: (id: string) => void}) {
  const notes = sources.filter(s => s.note && selected.includes(s.id));
  return <div className="source-picker">
    <div className="source-grid">
      {sources.map(s => {
        const on = selected.includes(s.id);
        return <button key={s.id} className={`source-tile ${on ? 'on' : ''}`} aria-pressed={on} onClick={() => onToggle(s.id)} title={s.name}>
          {on && <span className="source-check"><IconCheckThick width={12} height={12}/></span>}
          <SourceIcon source={s} size={40}/>
          <span className="source-name">{s.short}</span>
          {s.paid ? <ContentBadge size="xsmall" variant="solid" color="neutral">구독 필요</ContentBadge> : <span className="source-free">무료</span>}
        </button>;
      })}
    </div>
    {notes.map(s => <p key={s.id} className="source-note"><strong>{s.short}</strong> {s.note}</p>)}
  </div>;
}

/** 주제 칩(여러 개 고르기). available을 주면 그 주제만 보인다(매체별 주제). */
export function TopicChips({topics, selected, onToggle, available}: {topics: TopicInfo[]; selected: string[]; onToggle: (id: string) => void; available?: string[]}) {
  return <div className="topic-chips" role="group">
    {topics.filter(t => !available || available.includes(t.id)).map(t => {
      const on = selected.includes(t.id);
      return <Chip key={t.id} size="medium" variant={on ? 'solid' : 'outlined'} active={on} aria-pressed={on} onClick={() => onToggle(t.id)}
        leadingContent={on ? <IconCheck width={14} height={14}/> : undefined}>{t.name}</Chip>;
    })}
  </div>;
}

/** 목록에서 하나를 넣고 빼기. */
export const toggle = (list: string[], id: string) => list.includes(id) ? list.filter(x => x !== id) : [...list, id];
