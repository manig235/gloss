// Gloss로 보내기: 오른쪽 클릭 메뉴 두 개.
// - "선택한 글 Gloss로 분석": 고른 글을 gloss://text로 PC Gloss 앱에 보낸다.
// - "이 기사 Gloss로 열기": 지금 페이지 주소를 gloss://open으로 보낸다(앱 안 브라우저가 본문을 가져온다).
// 사용자가 메뉴를 누를 때만 동작한다. 페이지를 미리 읽거나 어디로도 전송하지 않는다.
import {openLink, textLink} from './link.js';

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create({id: 'gloss-text', title: '선택한 글 Gloss로 분석', contexts: ['selection']});
    chrome.contextMenus.create({id: 'gloss-open', title: '이 기사 Gloss로 열기', contexts: ['page']});
  });
});

chrome.contextMenus.onClicked.addListener(async (info, tab) => {
  if (!tab?.id) return;
  let link = null;
  if (info.menuItemId === 'gloss-text') link = textLink((await pageSelection(tab.id, info.frameId)) || info.selectionText || '');
  else if (info.menuItemId === 'gloss-open') link = openLink(info.pageUrl || tab.url || '');
  // 바깥 앱 링크로 이동하면 브라우저가 "Gloss 열기"를 묻고 앱이 받는다. 보던 페이지는 그대로 남는다.
  if (link) await chrome.tabs.update(tab.id, {url: link});
});

/**
 * 고른 글을 페이지에서 직접 읽는다(메뉴를 누른 탭에만 주어지는 activeTab 권한).
 * info.selectionText는 줄바꿈을 잃어 문단이 한 덩어리가 되기 때문. 못 읽으면(브라우저 내부 페이지·PDF 등) null.
 */
async function pageSelection(tabId, frameId) {
  try {
    const target = frameId ? {tabId, frameIds: [frameId]} : {tabId};
    const [result] = await chrome.scripting.executeScript({target, func: () => String(getSelection() ?? '')});
    return typeof result?.result === 'string' ? result.result : null;
  } catch {
    return null;
  }
}
