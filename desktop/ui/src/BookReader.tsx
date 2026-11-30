import {useState} from 'react';
import {Button, IconButton, Loading, Menu, MenuTrigger, MenuContent, MenuList, MenuItem, Divider} from '@montage-ui/core';
import {IconClose, IconList} from '@montage-ui/icon';
import type {BibleNoteView, BibleRefView, BookUiView} from './api';
import './books.css';

/*
 * 책 읽기 화면 조각(Reader.tsx가 쓴다). 안드로이드 books/BookReaderScreen.kt(머리·장 머리·끝·모드 메뉴)와
 * books/bible/BibleNoteSheet.kt(각주 시트)의 PC판.
 */

/** 창이 책 맨 앞일 때 위에: 책 제목·저자·출처 한 줄. */
export function BookHeader({ui}: {ui: BookUiView}) {
  return <header className="book-header">
    <p className="book-header-title">{ui.title}</p>
    {ui.author && <p className="book-header-author">{ui.author}</p>}
    {ui.attribution && <p className="book-header-attr">{ui.attribution}</p>}
  </header>;
}

/** 장 첫 문단 위: 편 이름(편의 첫 장일 때)과 장 제목. */
export function ChapterHead({head, ord}: {head: {part: string | null; chapter: string | null}; ord: number}) {
  if (!head.part && !head.chapter) return null;
  return <div className="chapter-head" data-head-for={ord}>
    {head.part && <h2 className="chapter-head-part">{head.part}</h2>}
    {head.chapter && <h2 className="chapter-head-title">{head.chapter}</h2>}
  </div>;
}

/** 본문 끝: 더 읽어 오는 중 / 다음 장 넣는 중 / 이전·다음 장 / 끝까지 읽었어요. */
export function BookFooter({ui, empty, onChapter}: {ui: BookUiView; empty: boolean; onChapter: (index: number) => void}) {
  if (empty) return <div className="book-wait">{ui.waiting ? <><Spinner/>이 장은 아직 넣는 중이에요</> : <Loading size={24}/>}</div>;
  if (ui.moreBelow) return <div className="book-wait"><Loading size={22}/></div>;
  if (ui.waiting) return <div className="book-wait"><Spinner/>다음 장을 넣는 중이에요</div>;
  if (ui.mode === 'continuous') return <div className="book-end"><hr/><p>끝까지 읽었어요</p></div>;
  const next = ui.next;
  return <div className="book-end">
    <hr/>
    <div className="book-nav">
      {ui.prev !== null && <Button size="medium" variant="outlined" color="assistive" onClick={() => onChapter(ui.prev!)}>이전 장</Button>}
      {next && <Button size="medium" disabled={!next.ready && ui.source === 'se'} onClick={() => onChapter(next.index)}>다음 장</Button>}
    </div>
    {!next && <p>끝까지 읽었어요</p>}
  </div>;
}

function Spinner() { return <span className="spin"><Loading size={16} variant="circular"/></span>; }

/** 읽기 모드 메뉴: 장 단위 / 한번에 읽기 / 목차. */
export function BookMenu({mode, onMode, onToc}: {mode: 'chapter' | 'continuous'; onMode: (m: 'chapter' | 'continuous') => void; onToc: () => void}) {
  const [open, setOpen] = useState(false);
  return <Menu open={open} onOpenChange={setOpen} value={mode} onValueChange={v => {
    setOpen(false);
    if (v === 'toc') onToc();
    else if (v === 'chapter' || v === 'continuous') onMode(v);
  }}>
    <MenuTrigger><IconButton aria-label="읽기 메뉴"><IconList width={22} height={22}/></IconButton></MenuTrigger>
    <MenuContent position="bottom-end" sx={{minWidth: '280px'}}>
      <MenuList>
        <MenuItem value="chapter" variant="radio" textProps={{description: '한 장씩 읽고 끝에서 다음 장으로'}}>장 단위로 읽기</MenuItem>
        <MenuItem value="continuous" variant="radio" textProps={{description: '장을 이어 붙여 끝까지 스크롤'}}>한번에 읽기</MenuItem>
      </MenuList>
      <Divider/>
      <MenuList>
        <MenuItem value="toc">목차</MenuItem>
      </MenuList>
    </MenuContent>
  </Menu>;
}

/** 성경 각주(단어 패널 자리): "Genesis 1:3 각주", 대체 번역은 기울임, 다른 구절은 눌러서 그 장·절로. */
export function NotePanel({note, cite, onClose, onRef}: {note: BibleNoteView; cite: string; onClose: () => void; onRef: (ref: BibleRefView) => void}) {
  return <aside className="word-panel note-panel" aria-label="각주">
    <div className="panel-close"><IconButton aria-label="닫기" onClick={onClose}><IconClose width={20} height={20}/></IconButton></div>
    <div className="panel-scroll">
      <h2 className="note-title">{cite} {note.fr} 각주</h2>
      <p className="note-body">{note.segs.map((s, i) => {
        if (s.kind === 'fqa') return <em key={i}>{s.text}</em>;
        if (s.kind === 'fv') return <sup key={i} className="note-verse">{s.text}</sup>;
        if (s.kind === 'ref' && s.ref) return <button key={i} className="link note-ref" onClick={() => onRef(s.ref!)}>{s.text}</button>;
        return <span key={i}>{s.text}</span>;
      })}</p>
    </div>
  </aside>;
}
