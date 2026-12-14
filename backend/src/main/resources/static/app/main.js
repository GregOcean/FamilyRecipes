import {
  state, t, api, el, toast, mediaUrl,
  loadSession, isLoggedIn, saveCurrentKitchen, setOnUnauthorized, openSheet
} from './api.js';
import { renderRecipesTab, openRecipeSearchSheet, openRecipeEditor } from './recipes.js';
import { renderStockTab, openAddStockSheet, openReceiptCameraFlow } from './stock.js';
import { renderMealsTab, openStickerComposer } from './meals.js';
import { renderMessagesTab, renderProfileTab, refreshUnreadCount } from './chat_profile.js';

loadSession();

// 注册 Service Worker
if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/app/sw.js', { scope: '/app/' }).catch(() => {});
  });
}

/* ==================== iOS Safari / 微信内打开的主屏幕引导横幅 ==================== */
function setupIosInstallBanner() {
  const banner = document.getElementById('installBanner');
  if (!banner) return;
  if (sessionStorage.getItem('fr_pwa_banner_closed') === '1') return;

  const ua = navigator.userAgent || '';
  const isWeChat = /MicroMessenger/i.test(ua);
  const isIos = /iPhone|iPad|iPod/i.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const isStandalone = window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true;

  if (isStandalone) return;

  let msg = '';
  if (isWeChat) {
    msg = t(
      '💡 点右上角「···」选择在 Safari / 浏览器中打开，即可添加到手机主屏幕全屏使用',
      '💡 Tap "···" top-right → Open in Safari, then Add to Home Screen'
    );
  } else if (isIos) {
    msg = t(
      '📲 点 Safari 底部「分享」按钮 →「添加到主屏幕」，即可生成独立全屏的家肴图标',
      '📲 Tap Safari’s Share button below → "Add to Home Screen" for full-screen app mode'
    );
  } else {
    return;
  }

  banner.replaceChildren(
    el('div', { className: 'grow' }, msg),
    el('button', {
      'aria-label': 'Close',
      onClick: () => {
        sessionStorage.setItem('fr_pwa_banner_closed', '1');
        banner.hidden = true;
      }
    }, '✕')
  );
  banner.hidden = false;
}

/* ==================== 厨房初始化与切换器 ==================== */
async function ensureKitchensLoaded() {
  if (!isLoggedIn()) return;
  try {
    const list = (await api('/api/kitchens', { silent401: true })) || [];
    state.kitchens = list;
    const matched = list.find(k => Number(k.id) === Number(state.kitchenId)) || list[0];
    if (matched) saveCurrentKitchen(matched);
  } catch {}
}

function openKitchenPickerSheet() {
  if (!isLoggedIn()) {
    switchTab('profile');
    return;
  }
  openSheet(async (panel, close) => {
    await ensureKitchensLoaded();
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('切换当前厨房', 'Switch Kitchen')),
      ...state.kitchens.map(k => {
        const active = Number(k.id) === Number(state.kitchenId);
        return el('div', {
          className: 'paper-card',
          style: {
            margin: '0 0 8px', display: 'flex', justifyContent: 'space-between', alignItems: 'center', cursor: 'pointer',
            background: active ? 'var(--pale)' : 'var(--surface)', borderColor: active ? 'var(--primary)' : 'var(--outline)'
          },
          onClick: () => {
            saveCurrentKitchen(k);
            close();
            renderAll();
          }
        },
          el('div', {},
            el('strong', { style: { color: 'var(--primary-dark)' } }, k.name),
            k.group_name ? el('div', { className: 'muted', style: { fontSize: '12px' } }, k.group_name) : null
          ),
          el('span', { style: { fontWeight: '800', color: 'var(--primary)' } }, active ? '✓' : '')
        );
      })
    );
  });
}

/* ==================== 顶栏与底栏渲染 ==================== */
function renderHeader() {
  const header = document.getElementById('appHeader');
  header.replaceChildren();

  const tab = state.activeTab;
  const showKitchen = ['recipes', 'stock', 'meals'].includes(tab);
  if (showKitchen) {
    header.appendChild(el('button', {
      className: 'kitchen-btn',
      onClick: openKitchenPickerSheet
    }, `${state.kitchenName || t('厨房', 'Kitchen')} ▾`));
  }

  if (tab === 'recipes') {
    header.appendChild(el('button', {
      className: 'search-pill',
      onClick: () => openRecipeSearchSheet(() => renderAll())
    }, state.recipeQuery || ('🔍 ' + t('搜菜名、食材、标签…', 'Search recipes…'))));
  } else if (tab === 'stock') {
    const inp = el('input', {
      className: 'search-input',
      type: 'search',
      value: state.stockQuery,
      placeholder: t('搜索库存或常备品…', 'Search stock or staples…'),
      onInput: e => { state.stockQuery = e.target.value; renderActiveTab(); }
    });
    header.appendChild(inp);
    header.appendChild(el('button', {
      className: 'icon-pill-btn',
      title: t('拍小票入库', 'Scan receipt'),
      onClick: () => openReceiptCameraFlow(() => renderActiveTab())
    }, '📷'));
  } else if (tab === 'meals') {
    header.appendChild(el('div', { style: { flex: '1' } }));
    header.appendChild(el('div', { className: 'seg-switch' },
      el('button', {
        className: state.mealTab === 'fridge' ? 'active' : '',
        onClick: () => { state.mealTab = 'fridge'; renderAll(); }
      }, t('🧊 冰箱门', '🧊 Fridge')),
      el('button', {
        className: state.mealTab === 'list' ? 'active' : '',
        onClick: () => { state.mealTab = 'list'; renderAll(); }
      }, t('📋 备菜单', '📋 Prep List'))
    ));
  } else if (tab === 'messages') {
    const inp = el('input', {
      className: 'search-input',
      type: 'search',
      value: state.messageQuery,
      placeholder: t('搜索家庭群或聊天…', 'Search chats…'),
      onInput: e => { state.messageQuery = e.target.value; renderActiveTab(); }
    });
    header.appendChild(inp);
  } else {
    header.appendChild(el('strong', { style: { flex: '1', fontSize: '18px', paddingLeft: '4px' } }, t('我的', 'Profile')));
  }

  // 在「菜谱」「消息」「我的」保留右上角头像（与 Android 端严格对齐）
  if (['recipes', 'messages', 'profile'].includes(tab)) {
    const avUrl = mediaUrl(state.userAvatar);
    header.appendChild(el('button', {
      className: 'avatar-btn',
      title: t('我的', 'Profile'),
      onClick: () => switchTab('profile')
    }, avUrl ? el('img', { src: avUrl }) : (isLoggedIn() ? (state.userName || '我').slice(0, 1) : '👤')));
  }
}

function renderNav() {
  const nav = document.getElementById('appNav');
  const items = [
    { key: 'recipes', ico: '📖', zh: '菜谱', en: 'Recipes' },
    { key: 'stock', ico: '🧊', zh: '库存', en: 'Stock' },
    { key: 'add', add: true },
    { key: 'meals', ico: '📅', zh: '安排', en: 'Plan' },
    { key: 'messages', ico: '💬', zh: '消息', en: 'Chats', badge: state.unreadTotal },
  ];

  nav.replaceChildren(...items.map(it => {
    if (it.add) {
      return el('button', {
        className: 'nav-add',
        'aria-label': t('新建', 'Create'),
        onClick: openQuickCreateSheet
      }, '＋');
    }
    return el('button', {
      className: 'nav-item' + (state.activeTab === it.key ? ' active' : ''),
      onClick: () => switchTab(it.key)
    },
      el('span', { className: 'ico' }, it.ico),
      el('span', {}, t(it.zh, it.en)),
      it.badge > 0 ? el('span', { className: 'badge-dot' }, it.badge > 99 ? '99+' : String(it.badge)) : null
    );
  }));
}

function openQuickCreateSheet() {
  if (!isLoggedIn()) {
    toast(t('请先登录后创建内容', 'Please sign in first'));
    switchTab('profile');
    return;
  }
  openSheet((panel, close) => {
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('快速记录', 'Quick Create')),
      el('div', { style: { display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px' } },
        el('button', { className: 'btn tonal', onClick: () => { close(); openRecipeEditor({ openAi: true, onSaved: () => renderActiveTab() }); } }, t('✨ AI 整理菜谱', '✨ AI Recipe')),
        el('button', { className: 'btn', onClick: () => { close(); openRecipeEditor({ onSaved: () => renderActiveTab() }); } }, t('📖 手写新菜谱', '📖 New Recipe')),
        el('button', { className: 'btn tonal', onClick: () => { close(); openReceiptCameraFlow(() => { if (state.activeTab === 'stock') renderActiveTab(); }); } }, t('📷 拍小票入库', '📷 Scan Receipt')),
        el('button', { className: 'btn', onClick: () => { close(); openAddStockSheet(null, () => { if (state.activeTab === 'stock') renderActiveTab(); }); } }, t('🥦 记食材入库', '🥦 Add Stock')),
        el('button', { className: 'btn', style: { gridColumn: '1 / -1' }, onClick: () => { close(); openStickerComposer({ onSaved: () => { if (state.activeTab === 'meals') renderActiveTab(); } }); } }, t('📌 贴一张冰箱点菜贴纸', '📌 Stick a Meal Plan'))
      )
    );
  });
}

async function renderActiveTab() {
  const main = document.getElementById('appMain');
  const tab = state.activeTab;
  if (['stock', 'meals', 'messages'].includes(tab) && !isLoggedIn()) {
    state.activeTab = 'profile';
    renderHeader();
    renderNav();
    await renderProfileTab(main, { onSessionChanged: handleSessionChange });
    return;
  }

  if (tab === 'recipes') {
    await renderRecipesTab(main);
  } else if (tab === 'stock') {
    await renderStockTab(main);
  } else if (tab === 'meals') {
    await renderMealsTab(main, {
      onJumpStock: storageZone => {
        state.stockMode = 'stock';
        state.stockStorageFilter = storageZone;
        switchTab('stock');
      }
    });
  } else if (tab === 'messages') {
    await renderMessagesTab(main);
  } else {
    await renderProfileTab(main, { onSessionChanged: handleSessionChange });
  }
}

function switchTab(nextTab) {
  if (['stock', 'meals', 'messages'].includes(nextTab) && !isLoggedIn()) {
    toast(t('请先登录账号', 'Please sign in first'));
    state.activeTab = 'profile';
  } else {
    state.activeTab = nextTab;
  }
  renderAll();
}

async function renderAll() {
  renderHeader();
  renderNav();
  await renderActiveTab();
}

async function handleSessionChange() {
  if (isLoggedIn()) {
    await ensureKitchensLoaded();
    refreshUnreadCount(() => renderNav());
    state.activeTab = 'recipes';
  } else {
    state.activeTab = 'profile';
  }
  await renderAll();
}

setOnUnauthorized(() => {
  state.activeTab = 'profile';
  renderAll();
});

window.addEventListener('fr:navigate', e => {
  if (e.detail?.tab) switchTab(e.detail.tab);
});
window.addEventListener('fr:header-refresh', () => renderHeader());
window.addEventListener('fr:rerender', () => renderAll());
window.addEventListener('fr:open-kitchen-picker', () => openKitchenPickerSheet());
window.addEventListener('fr:reload-kitchens', async () => {
  await ensureKitchensLoaded();
  renderHeader();
});
window.addEventListener('fr:switch-kitchen-and-tab', async e => {
  await ensureKitchensLoaded();
  const targetK = state.kitchens.find(k => Number(k.id) === Number(e.detail?.kitchenId));
  if (targetK) saveCurrentKitchen(targetK);
  state.mealTab = 'fridge';
  switchTab(e.detail?.tab || 'meals');
});

// 启动初始化
(async () => {
  setupIosInstallBanner();
  if (isLoggedIn()) {
    await ensureKitchensLoaded();
    refreshUnreadCount(() => renderNav());
    setInterval(() => refreshUnreadCount(() => renderNav()), 15000);
  }
  await renderAll();
})();
