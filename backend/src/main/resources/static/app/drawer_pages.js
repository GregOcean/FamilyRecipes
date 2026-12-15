// 侧边抽屉栏与「我的」页全部二级功能 + 第二阶段能力（Web Push 锁屏通知、二维码名片与扫码、JSON批量导入、回收站、做菜记录、成就、HTML备份、深色模式）

import {
  state, t, api, el, toast, mediaUrl, isLoggedIn, setLanguage,
  clearSession, saveCurrentKitchen, openSheet, openOverlay, pickImageFile
} from './api.js';
import { openRecipeDetail } from './recipes.js';
import { openReceiptCameraFlow } from './stock.js';
import { renderQrSvg, parseFriendQrPayload } from './qr.js';

const HISTORY_KEY = 'fr_pwa_browse_history_v1';
const THEME_KEY = 'fr_pwa_theme_mode'; // system | light | dark

export function applySavedTheme() {
  const mode = localStorage.getItem(THEME_KEY) || 'system';
  const prefersDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
  const isDark = mode === 'dark' || (mode === 'system' && prefersDark);
  document.documentElement.dataset.theme = isDark ? 'dark' : 'light';
}

export function setThemeMode(mode) {
  localStorage.setItem(THEME_KEY, mode);
  applySavedTheme();
}

export function getThemeMode() {
  return localStorage.getItem(THEME_KEY) || 'system';
}

export function recordBrowseHistory(recipe) {
  if (!recipe?.id || !recipe?.name) return;
  try {
    const arr = JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]');
    const filtered = (Array.isArray(arr) ? arr : []).filter(x => Number(x.id) !== Number(recipe.id));
    filtered.unshift({
      id: recipe.id,
      name: recipe.name,
      cover_image: recipe.cover_image || recipe.coverImage || '',
      cooking_time: recipe.cooking_time || null,
      viewedAt: new Date().toISOString(),
    });
    localStorage.setItem(HISTORY_KEY, JSON.stringify(filtered.slice(0, 60)));
  } catch {}
}

function requireAuth() {
  if (isLoggedIn()) return true;
  toast(t('请先登录账号', 'Please sign in first'));
  window.dispatchEvent(new CustomEvent('fr:navigate', { detail: { tab: 'profile' } }));
  return false;
}

/* ==================== 1. 我的菜谱集合（创建的 / 收藏 / 会做 / 爱吃） ==================== */
export function openRecipeCollectionPage(kind = 'created') {
  if (!requireAuth()) return;
  const titles = {
    created: t('我创建的菜谱', 'My Created Recipes'),
    favorites: t('我的收藏', 'My Favorites'),
    likes: t('我爱吃的菜谱', 'Recipes I Like'),
    known: t('我会做的菜谱', 'Recipes I Can Cook'),
  };
  openOverlay(titles[kind] || titles.created, async (body) => {
    body.replaceChildren(el('div', { className: 'empty-box' }, t('正在加载…', 'Loading…')));
    try {
      let items = [];
      if (kind === 'created') items = (await api('/api/recipes/my-created?pageNum=1&pageSize=100'))?.list || [];
      else if (kind === 'favorites') items = (await api('/api/recipes/my-favorites?pageNum=1&pageSize=100'))?.list || [];
      else if (kind === 'likes') items = (await api('/api/recipes/my-likes?pageNum=1&pageSize=100'))?.list || [];
      else {
        const res = await api('/api/recipes/browse?scope=discovery&sources=known&page=1');
        items = res?.list || res?.items || [];
      }
      if (!items.length) {
        body.replaceChildren(el('div', { className: 'empty-box' }, t('暂无菜谱记录', 'No recipes yet')));
        return;
      }
      body.replaceChildren(...items.map(r => el('div', {
        className: 'recipe-list-row',
        onClick: () => openRecipeDetail(r.id)
      },
        el('div', { className: 'recipe-list-thumb' }, r.cover_image ? el('img', { src: mediaUrl(r.cover_image) }) : '🍲'),
        el('div', { style: { flex: '1', minWidth: '0' } },
          el('div', { className: 'recipe-title' }, r.name),
          el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '4px' } },
            [r.cooking_time ? `⏱ ${r.cooking_time}m` : '', (r.like_count || 0) > 0 ? `♥ ${r.like_count}` : ''].filter(Boolean).join(' · ')
          )
        )
      )));
    } catch (e) {
      body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
    }
  });
}

/* ==================== 2. 做菜记录 ==================== */
export function openCookingRecordsPage() {
  if (!requireAuth()) return;
  openOverlay(t('做菜记录', 'Cooking Records'), async (body) => {
    body.replaceChildren(el('div', { className: 'empty-box' }, t('正在加载…', 'Loading…')));
    try {
      const rows = (await api('/api/cooking-records')) || [];
      if (!rows.length) {
        body.replaceChildren(el('div', { className: 'empty-box' }, t('还没有做菜打卡记录，在菜谱详情或备菜单完成做菜后会记录在这里～', 'No cooking records yet')));
        return;
      }
      body.replaceChildren(...rows.map(rec => el('div', {
        className: 'paper-card',
        style: { cursor: rec.recipe_id ? 'pointer' : 'default' },
        onClick: () => rec.recipe_id && openRecipeDetail(rec.recipe_id)
      },
        el('div', { className: 'row-between' },
          el('strong', { style: { fontSize: '15.5px' } }, rec.recipe_name || `#${rec.recipe_id || ''}`),
          el('span', { className: 'muted', style: { fontSize: '12px' } }, String(rec.cooked_at || '').slice(0, 16).replace('T', ' '))
        ),
        rec.notes ? el('div', { style: { marginTop: '5px', fontSize: '14px' } }, rec.notes) : null
      )));
    } catch (e) {
      body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
    }
  });
}

/* ==================== 3. 烹饪成就墙 ==================== */
export function openAchievementsPage() {
  if (!requireAuth()) return;
  openOverlay(t('烹饪成就', 'Achievements'), async (body) => {
    try {
      const data = await api('/api/achievements');
      const items = data?.achievements || data?.items || data?.list || [];
      const unlockedCount = items.filter(a => a.unlocked || a.unlocked_at).length;
      body.replaceChildren(
        el('div', { className: 'paper-card', style: { background: 'var(--pale)' } },
          el('strong', { style: { color: 'var(--primary-dark)', fontSize: '16px' } },
            t(`🏆 已解锁 ${unlockedCount} / ${items.length} 项厨房成就`, `🏆 Unlocked ${unlockedCount} / ${items.length} achievements`))
        ),
        ...(items.length ? items.map(a => {
          const done = Boolean(a.unlocked || a.unlocked_at);
          return el('div', { className: 'paper-card', style: { opacity: done ? '1' : '0.68' } },
            el('div', { className: 'row-between' },
              el('strong', {}, `${done ? '🏅 ' : '🔒 '}${a.title || a.name || a.code}`),
              el('span', { className: 'reason-badge' }, done ? t('已达成 ✓', 'Unlocked ✓') : `${a.progress || 0}/${a.target || 1}`)
            ),
            a.description ? el('div', { className: 'muted', style: { fontSize: '13px', marginTop: '4px' } }, a.description) : null
          );
        }) : [el('div', { className: 'empty-box' }, t('继续记录三餐解锁成就徽章吧！', 'Keep cooking to unlock badges!'))])
      );
      api('/api/achievements/seen', { method: 'POST', body: {} }).catch(() => {});
    } catch (e) {
      body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
    }
  });
}

/* ==================== 4. 最近浏览历史 ==================== */
export function openBrowseHistoryPage() {
  openOverlay(t('最近浏览', 'Browse History'), (body, close, head) => {
    let list = [];
    try { list = JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]') || []; } catch {}
    if (list.length) {
      head.appendChild(el('button', {
        className: 'btn sm',
        onClick: () => {
          localStorage.removeItem(HISTORY_KEY);
          body.replaceChildren(el('div', { className: 'empty-box' }, t('已清空浏览记录', 'History cleared')));
        }
      }, t('清空', 'Clear')));
    }
    if (!list.length) {
      body.replaceChildren(el('div', { className: 'empty-box' }, t('还没有浏览过菜谱详情', 'No recently viewed recipes')));
      return;
    }
    body.replaceChildren(...list.map(r => el('div', {
      className: 'recipe-list-row',
      onClick: () => openRecipeDetail(r.id)
    },
      el('div', { className: 'recipe-list-thumb' }, r.cover_image ? el('img', { src: mediaUrl(r.cover_image) }) : '🍲'),
      el('div', { style: { flex: '1' } },
        el('div', { className: 'recipe-title' }, r.name),
        el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '3px' } }, (r.viewedAt || '').slice(0, 16).replace('T', ' '))
      )
    )));
  });
}

/* ==================== 5. 好友、我的二维码名片 & 摄像头扫码加好友 ==================== */
export function openMyQrCardSheet() {
  if (!requireAuth()) return;
  const payload = `familyrecipes://add_friend?userId=${state.userId}`;
  openSheet((panel) => {
    const svgEl = renderQrSvg(payload, 210);
    panel.append(
      el('div', { style: { textAlign: 'center', padding: '6px 0 10px' } },
        el('strong', { style: { fontSize: '19px', display: 'block', marginBottom: '4px' } }, state.userName || t('我的名片码', 'My QR Card')),
        el('div', { className: 'muted', style: { fontSize: '12.5px', marginBottom: '14px' } }, `ID: ${state.userId} · ${state.userEmail}`),
        svgEl,
        el('p', { className: 'muted', style: { fontSize: '12.5px', marginTop: '12px' } },
          t('让家人用家肴 App（Android 或 iOS 网页版）扫一扫即可添加好友', 'Scan with FamilyRecipes on Android or iOS to add as friend'))
      )
    );
  });
}

export function openQrScannerPage(onFriendAdded) {
  if (!requireAuth()) return;
  let stream = null;
  let scanTimer = null;

  const stopCamera = () => {
    if (scanTimer) { clearInterval(scanTimer); scanTimer = null; }
    if (stream) { stream.getTracks().forEach(tr => tr.stop()); stream = null; }
  };

  openOverlay(t('扫好友名片码', 'Scan Friend QR'), async (body, close, head) => {
    const backBtn = head.querySelector('button');
    if (backBtn) backBtn.onclick = () => { stopCamera(); close(); };
    head.appendChild(el('button', { className: 'btn sm tonal', onClick: openMyQrCardSheet }, t('我的名片码', 'My QR')));

    const video = el('video', {
      autoplay: true, playsinline: true, muted: true,
      style: { width: '100%', maxHeight: '300px', objectFit: 'cover', borderRadius: '16px', background: '#1C1917' }
    });
    const statusLine = el('div', { className: 'muted', style: { textAlign: 'center', fontSize: '13px', margin: '8px 0' } },
      t('将对方名片二维码对准取景框，或从相册选择二维码截图', 'Align friend QR code in frame, or pick screenshot from Photos'));

    const handleAddByUserId = async uid => {
      if (!uid || uid <= 0) { toast(t('未识别到有效的家肴好友名片码', 'Invalid friend QR code')); return; }
      if (uid === state.userId) { toast(t('不能添加自己为好友', 'Cannot add yourself')); return; }
      stopCamera();
      try {
        await api('/api/friends/add', { method: 'POST', body: { friendId: uid } });
        toast(t('🎉 好友邀请已发送！', '🎉 Friend invitation sent!'));
        close();
        if (onFriendAdded) onFriendAdded();
      } catch (e) { toast(e); }
    };

    const pickQrFromGallery = async () => {
      const f = await pickImageFile({ camera: false });
      if (!f) return;
      if (!('BarcodeDetector' in window)) {
        toast(t('当前系统浏览器暂不支持相册离线解码，请直接在下方输入对方 ID 或邮箱添加', 'Please enter their ID or email below'));
        return;
      }
      try {
        const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
        const bmp = await createImageBitmap(f);
        const codes = await detector.detect(bmp);
        const uid = codes.map(c => parseFriendQrPayload(c.rawValue)).find(Boolean);
        await handleAddByUserId(uid);
      } catch (e) { toast(t('未能从图片识别出二维码', 'Could not decode QR from image')); }
    };

    const manualInp = el('input', { className: 'field-input', placeholder: t('或直接输入对方的数字 ID / 邮箱搜索', 'Or enter User ID / Email') });

    body.append(
      el('div', { className: 'paper-card' },
        video,
        statusLine,
        el('button', { className: 'btn tonal', style: { width: '100%' }, onClick: pickQrFromGallery }, t('🖼 从相册选择名片码截图', '🖼 Pick QR Screenshot from Photos'))
      ),
      el('div', { className: 'paper-card' },
        el('div', { className: 'field-label', style: { marginTop: '0' } }, t('输入 ID 或邮箱直加好友', 'Add by User ID or Email')),
        el('div', { className: 'row-center' },
          manualInp,
          el('button', {
            className: 'btn primary sm', style: { minHeight: '42px' },
            onClick: async () => {
              const v = manualInp.value.trim();
              if (!v) return;
              if (/^[1-9][0-9]*$/.test(v)) {
                await handleAddByUserId(Number(v));
              } else {
                try {
                  const found = (await api(`/api/friends/search?query=${encodeURIComponent(v)}`)) || [];
                  if (!found.length) { toast(t('未找到该用户', 'User not found')); return; }
                  await handleAddByUserId(found[0].id);
                } catch (e) { toast(e); }
              }
            }
          }, t('发送邀请', 'Add'))
        )
      )
    );

    // 启动后置摄像头实时扫码
    try {
      if (navigator.mediaDevices?.getUserMedia) {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
        video.srcObject = stream;
        if ('BarcodeDetector' in window) {
          const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
          scanTimer = setInterval(async () => {
            if (video.readyState < 2) return;
            try {
              const codes = await detector.detect(video);
              const uid = codes.map(c => parseFriendQrPayload(c.rawValue)).find(Boolean);
              if (uid) await handleAddByUserId(uid);
            } catch {}
          }, 350);
        } else {
          statusLine.textContent = t('提示：您的 iOS 版本较旧，可直接让对方看您的「我的名片码」，或在下方输对方 ID/邮箱添加', 'Tip: Show "My QR" or enter their ID/email below');
        }
      }
    } catch {
      statusLine.textContent = t('未授予相机权限，可使用相册选码或在下方输入对方 ID / 邮箱添加', 'Camera unavailable — pick from Photos or enter ID/email below');
    }
  });
}

export function openScanMenuSheet() {
  if (!requireAuth()) return;
  openSheet((panel, close) => {
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('扫一扫', 'Scan')),
      el('div', { style: { display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '10px' } },
        el('button', {
          className: 'btn tonal', style: { height: '72px', flexDirection: 'column' },
          onClick: () => { close(); openReceiptCameraFlow(); }
        }, el('span', { style: { fontSize: '20px' } }, '🧾'), el('span', {}, t('扫小票入库', 'Scan Receipt'))),
        el('button', {
          className: 'btn', style: { height: '72px', flexDirection: 'column' },
          onClick: () => { close(); openQrScannerPage(); }
        }, el('span', { style: { fontSize: '20px' } }, '📷'), el('span', {}, t('扫好友名片', 'Scan Friend QR')))
      )
    );
  });
}

export function openFriendsPage() {
  if (!requireAuth()) return;
  openOverlay(t('我的好友', 'My Friends'), async (body, close, head) => {
    head.appendChild(el('div', { className: 'row-center' },
      el('button', { className: 'btn sm', onClick: openMyQrCardSheet }, t('名片码', 'My QR')),
      el('button', { className: 'btn sm tonal', onClick: () => openQrScannerPage(load) }, t('＋加好友', '＋Add'))
    ));
    async function load() {
      try {
        const list = (await api('/api/friends/list')) || [];
        if (!list.length) {
          body.replaceChildren(el('div', { className: 'empty-box' },
            el('p', {}, t('还没有添加好友，展示名片码或扫一扫添加家人吧！', 'No friends yet — scan or share your QR card!')),
            el('button', { className: 'btn sm primary', onClick: () => openQrScannerPage(load) }, t('去添加好友', 'Add Friend'))
          ));
          return;
        }
        body.replaceChildren(...list.map(fr => {
          const u = fr.friend || fr;
          return el('div', { className: 'paper-card', style: { display: 'flex', justifyContent: 'space-between', alignItems: 'center' } },
            el('div', {},
              el('strong', { style: { fontSize: '15.5px' } }, fr.nickname || u.username),
              el('div', { className: 'muted', style: { fontSize: '12px' } }, u.email || `ID: ${u.id}`)
            ),
            el('span', { className: 'muted', style: { fontSize: '12px' } }, `ID: ${u.id}`)
          );
        }));
      } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
    }
    await load();
  });
}

/* ==================== 6. 家庭群组管理 & 厨房管理 ==================== */
export function openGroupsManagePage() {
  if (!requireAuth()) return;
  openOverlay(t('家庭群组管理', 'Family Groups'), async (body) => {
    const load = async () => {
      try {
        const groups = ((await api('/api/groups/list')) || []).filter(g => !g.personal);
        body.replaceChildren(
          el('div', { style: { padding: '0 12px 10px' } },
            el('button', {
              className: 'btn primary', style: { width: '100%' },
              onClick: async () => {
                const nm = prompt(t('新家庭群名称（将同步创建专属共享厨房）：', 'New family group name:'));
                if (!nm || !nm.trim()) return;
                await api('/api/groups/create', { method: 'POST', body: { name: nm.trim(), create_kitchen: true, kitchen_name: nm.trim() + t('的厨房', ' Kitchen') } });
                window.dispatchEvent(new CustomEvent('fr:reload-kitchens'));
                load();
              }
            }, t('＋ 新建家庭群与共享厨房', '＋ New Family Group & Kitchen'))
          ),
          ...(groups.length ? groups.map(g => el('div', { className: 'paper-card' },
            el('div', { className: 'row-between' },
              el('div', {},
                el('strong', { style: { fontSize: '16px' } }, g.name),
                el('div', { className: 'muted', style: { fontSize: '12px' } }, t(`${g.member_count || 1} 位成员`, `${g.member_count || 1} members`))
              ),
              el('div', { className: 'row-center' },
                Number(g.manager_id) === state.userId ? el('button', {
                  className: 'btn sm',
                  onClick: async () => {
                    const next = prompt(t('重命名群组：', 'Rename group:'), g.name);
                    if (!next || !next.trim()) return;
                    await api(`/api/groups/${g.id}`, { method: 'PUT', body: { name: next.trim(), description: g.description || '' } });
                    load();
                  }
                }, t('改名', 'Rename')) : el('button', {
                  className: 'btn sm danger',
                  onClick: async () => {
                    if (!confirm(t(`退出群组「${g.name}」？`, `Leave "${g.name}"?`))) return;
                    await api(`/api/groups/${g.id}/leave`, { method: 'POST' });
                    window.dispatchEvent(new CustomEvent('fr:reload-kitchens'));
                    load();
                  }
                }, t('退群', 'Leave'))
              )
            )
          )) : [el('div', { className: 'empty-box' }, t('还没有创建或加入家庭群组', 'No family groups yet'))])
        );
      } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
    };
    await load();
  });
}

export function openKitchensManagePage() {
  if (!requireAuth()) return;
  openOverlay(t('厨房管理', 'Kitchens'), async (body) => {
    const load = async () => {
      try {
        const ks = (await api('/api/kitchens')) || [];
        state.kitchens = ks;
        body.replaceChildren(...ks.map(k => {
          const isCur = Number(k.id) === Number(state.kitchenId);
          return el('div', {
            className: 'paper-card',
            style: { borderColor: isCur ? 'var(--primary)' : 'var(--outline)', background: isCur ? 'var(--pale)' : 'var(--surface)' }
          },
            el('div', { className: 'row-between' },
              el('div', {},
                el('strong', { style: { fontSize: '16px', color: 'var(--primary-dark)' } }, k.name),
                el('div', { className: 'muted', style: { fontSize: '12px' } }, k.group_name || '')
              ),
              el('div', { className: 'row-center' },
                !isCur ? el('button', {
                  className: 'btn sm primary',
                  onClick: () => { saveCurrentKitchen(k); window.dispatchEvent(new CustomEvent('fr:rerender')); load(); toast(t(`已切换至 ${k.name}`, `Switched to ${k.name}`)); }
                }, t('切换使用', 'Switch')) : el('span', { className: 'reason-badge' }, t('当前使用 ✓', 'Active ✓')),
                el('button', {
                  className: 'btn sm',
                  onClick: async () => {
                    const nm = prompt(t('修改厨房名称：', 'Rename kitchen:'), k.name);
                    if (!nm || !nm.trim()) return;
                    const updated = await api(`/api/kitchens/${k.id}`, { method: 'PUT', body: { name: nm.trim() } });
                    if (isCur && updated) saveCurrentKitchen(updated);
                    window.dispatchEvent(new CustomEvent('fr:header-refresh'));
                    load();
                  }
                }, t('改名', 'Rename'))
              )
            )
          );
        }));
      } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
    };
    await load();
  });
}

/* ==================== 7. 批量 JSON 导入菜谱 & 回收站 ==================== */
const AI_JSON_PROMPT = `请把下面提供的菜谱笔记/表格整理为家肴标准 JSON 数组（只输出纯 JSON）：
[
  {
    "name": "菜名（必填）",
    "notes": "心得备注",
    "cooking_time": 20,
    "visibility": "group",
    "ingredients": [{"name": "食材名", "amount": "用量", "is_main": true}],
    "steps": [{"description": "步骤说明", "duration": 5}],
    "tags": {"cuisine": ["家常菜"], "taste": ["咸鲜"]},
    "external_recipes": [{"title": "教程", "url": "https://..."}]
  }
]`;

export function openBatchImportPage() {
  if (!requireAuth()) return;
  openOverlay(t('批量导入菜谱 (JSON)', 'Batch JSON Import'), async (body) => {
    const fileInp = el('input', { type: 'file', accept: '.json,application/json', hidden: true });
    const resBox = el('div');
    const batchesBox = el('div');

    const loadBatches = async () => {
      try {
        const list = (await api('/api/import/batches?limit=30')) || [];
        if (!list.length) { batchesBox.replaceChildren(); return; }
        batchesBox.replaceChildren(
          el('div', { className: 'section-title' }, t('历史导入批次（可按批撤销）', 'Import Batches')),
          ...list.map(b => el('div', { className: 'paper-card' },
            el('div', { className: 'row-between' },
              el('strong', {}, b.source_name || b.batch_id.slice(0, 8)),
              el('span', { className: 'muted', style: { fontSize: '12px' } }, b.created_at || '')
            ),
            el('div', { className: 'muted', style: { fontSize: '12.5px', marginTop: '4px' } },
              `${b.kitchen_name || ''} · ${t(`成功 ${b.imported_count} / 跳过 ${b.skipped_count} / 失败 ${b.failed_count}`, `Imported ${b.imported_count}`)}`
            ),
            b.sample_names ? el('div', { style: { fontSize: '13px', marginTop: '4px' } }, b.sample_names) : null,
            b.active_recipe_count > 0 ? el('button', {
              className: 'btn sm danger', style: { marginTop: '8px' },
              onClick: async () => {
                if (!confirm(t(`确定撤销该批次并移除其中的 ${b.active_recipe_count} 道菜谱吗？`, 'Delete this import batch?'))) return;
                await api(`/api/import/batches/${b.batch_id}`, { method: 'DELETE' });
                toast(t('已撤销该批导入', 'Batch deleted'));
                loadBatches();
              }
            }, t('撤销整批导入', 'Rollback Batch')) : null
          ))
        );
      } catch {}
    };

    fileInp.onchange = async () => {
      const f = fileInp.files?.[0];
      if (!f) return;
      resBox.replaceChildren(el('div', { className: 'paper-card' }, t('正在上传并解析导入…', 'Uploading & importing…')));
      try {
        const fd = new FormData();
        fd.append('file', f, f.name);
        const q = state.kitchenId ? `?kitchen_id=${state.kitchenId}` : '';
        const r = await api(`/api/import/upload${q}`, { method: 'POST', formData: fd });
        resBox.replaceChildren(el('div', { className: 'paper-card', style: { background: 'var(--pale)' } },
          el('strong', { style: { color: 'var(--primary-dark)' } },
            t(`🎉 导入完成：成功 ${r.imported} 道 · 跳过 ${r.skipped} 道 · 失败 ${r.failed} 道`,
              `🎉 Imported ${r.imported} · Skipped ${r.skipped} · Failed ${r.failed}`))
        ));
        loadBatches();
      } catch (e) {
        resBox.replaceChildren(el('div', { className: 'paper-card', style: { color: 'var(--danger)' } }, e.message));
      }
    };

    body.append(
      fileInp,
      el('div', { className: 'paper-card' },
        el('div', { className: 'muted', style: { fontSize: '13px', marginBottom: '10px' } },
          t(`将把 JSON 菜谱批量导入当前选中的厨房「${state.kitchenName || '默认厨房'}」。你可以先复制下方 AI 提示词，丢给任意大模型把你的备忘录/Excel 转为标准 JSON 文件。`,
            `Imports recipes into current kitchen "${state.kitchenName || 'Kitchen'}".`)
        ),
        el('button', { className: 'btn primary', style: { width: '100%', marginBottom: '8px' }, onClick: () => { fileInp.value = ''; fileInp.click(); } },
          t('📂 选择 .json 文件上传导入', '📂 Pick .json File to Import')),
        el('button', {
          className: 'btn tonal', style: { width: '100%' },
          onClick: async () => {
            await navigator.clipboard.writeText(AI_JSON_PROMPT);
            toast(t('AI 转换提示词已复制到剪贴板！', 'AI conversion prompt copied!'));
          }
        }, t('📋 一键复制 AI 转换 JSON 提示词', '📋 Copy AI JSON Prompt'))
      ),
      resBox,
      batchesBox
    );
    loadBatches();
  });
}

export function openTrashPage() {
  if (!requireAuth()) return;
  openOverlay(t('最近删除（回收站）', 'Recently Deleted'), async (body) => {
    const load = async () => {
      try {
        const items = (await api('/api/trash')) || [];
        if (!items.length) {
          body.replaceChildren(el('div', { className: 'empty-box' }, t('回收站是空的', 'Trash is empty')));
          return;
        }
        body.replaceChildren(...items.map(it => el('div', { className: 'paper-card', style: { display: 'flex', justifyContent: 'space-between', alignItems: 'center' } },
          el('div', {},
            el('strong', {}, it.title || it.name || `#${it.id}`),
            el('div', { className: 'muted', style: { fontSize: '12px' } }, `${it.type || ''} · ${String(it.deleted_at || '').slice(0, 16).replace('T', ' ')}`)
          ),
          el('button', {
            className: 'btn sm tonal',
            onClick: async () => {
              await api(`/api/trash/${encodeURIComponent(it.type)}/${encodeURIComponent(it.id)}/restore`, { method: 'POST' });
              toast(t('已恢复！', 'Restored!'));
              load();
            }
          }, t('恢复', 'Restore'))
        )));
      } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
    };
    await load();
  });
}

/* ==================== 8. 使用指南 ==================== */
export function openGuidePage() {
  openOverlay(t('使用指南', 'User Guide'), (body) => {
    const sections = [
      [t('🍎 iPhone 添加到桌面与开启锁屏通知', '🍎 iPhone Home Screen & Push Alerts'),
       t('1. 在 Safari 打开本页面，点底部分享按钮 → 选择「添加到主屏幕」；\n2. 从手机桌面点开「家肴」图标后，进入「系统设置 → 开启离线消息推送」，iOS 16.4+ 即可在锁屏收到家人的点菜、公告板与群聊提醒！',
         '1. In Safari tap Share → "Add to Home Screen".\n2. Open FamilyRecipes from your Home Screen, then go to Settings → Enable Push Notifications to receive lock-screen alerts on iOS 16.4+.')],
      [t('🧊 银灰双门冰箱与手写公告板', '🧊 Fridge Door & Bulletin Board'),
       t('• 上门贴 7 日点菜贴纸：全家可同时在一张贴纸上加菜，点击复选框或「✓ 整顿做完」会自动在家庭群发开饭通知；\n• 下门手写公告板：支持 5 支彩色马克笔，提到“泡香菇”等食材时首页还会智能提权相关菜谱；\n• 拉动右侧上下门金属把手，可分别直达「冷藏」与「冷冻」库存！',
         '• Upper door: 7-day collaborative meal stickers.\n• Lower door: 5-color dry-erase family bulletin board.\n• Tap upper/lower metallic handles to jump straight to Chill or Freezer stock!')],
      [t('★ 厨房常备档案 & AI 拍照识图', '★ Pantry Staples & AI Scan'),
       t('• 在「库存」右上角切到「★ 常备」，保存家里认准的调料品牌与正面包装照，买菜绝不买错同款；\n• 点右上角相机可拍超市小票一键 AI 入库；新建菜谱时支持粘贴任意文案 AI 结构化整理，并实时检测同名/近义菜避免重复录入。',
         '• Switch to ★ Staples in Stock to save go-to brands & package photos.\n• Use AI receipt scan & AI text-to-recipe parser anytime.')],
    ];
    body.replaceChildren(...sections.map(([title, text]) => el('div', { className: 'paper-card' },
      el('strong', { style: { display: 'block', fontSize: '16px', color: 'var(--primary-dark)', marginBottom: '6px' } }, title),
      el('div', { style: { whiteSpace: 'pre-wrap', lineHeight: '1.6', fontSize: '14px' } }, text)
    )));
  });
}

/* ==================== 9. Web Push 订阅辅助 + 系统设置 ==================== */
function urlBase64ToUint8Array(base64String) {
  const padding = '='.repeat((4 - base64String.length % 4) % 4);
  const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
  const raw = atob(base64);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; ++i) out[i] = raw.charCodeAt(i);
  return out;
}

function arrayBufferToBase64Url(buf) {
  const bytes = new Uint8Array(buf);
  let bin = '';
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

async function toggleWebPushSubscription(enable) {
  if (!('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window)) {
    const isIos = /iPhone|iPad|iPod/i.test(navigator.userAgent || '');
    throw new Error(isIos
      ? t('请先在 Safari 点底部分享 →「添加到主屏幕」，然后从桌面图标打开家肴即可开启 iOS 锁屏推送（需 iOS 16.4+）',
          'Add to Home Screen in Safari first, then open from your Home Screen to enable iOS Push (iOS 16.4+)')
      : t('当前浏览器环境不支持 Web Push 推送', 'Web Push is not supported in this browser'));
  }
  const reg = await navigator.serviceWorker.ready;
  const existing = await reg.pushManager.getSubscription();
  if (!enable) {
    if (existing) {
      await api('/api/push/unsubscribe', { method: 'POST', body: { endpoint: existing.endpoint } }).catch(() => {});
      await existing.unsubscribe();
    }
    return false;
  }
  const perm = await Notification.requestPermission();
  if (perm !== 'granted') {
    throw new Error(t('请在系统设置中允许通知权限', 'Notification permission was denied'));
  }
  const info = await api('/api/push/vapid-public-key');
  const sub = existing || await reg.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: urlBase64ToUint8Array(info.public_key),
  });
  const p256dh = arrayBufferToBase64Url(sub.getKey('p256dh'));
  const auth = arrayBufferToBase64Url(sub.getKey('auth'));
  await api('/api/push/subscribe', {
    method: 'POST',
    body: { endpoint: sub.endpoint, p256dh, auth, user_agent: navigator.userAgent.slice(0, 190) }
  });
  return true;
}

export function openSettingsPage(onSessionChanged) {
  openOverlay(t('系统设置', 'Settings'), async (body, close) => {
    const themeSel = el('select', {
      className: 'field-input',
      onChange: e => setThemeMode(e.target.value)
    },
      el('option', { value: 'system', selected: getThemeMode() === 'system' }, t('跟随系统', 'Follow System')),
      el('option', { value: 'light', selected: getThemeMode() === 'light' }, t('温暖浅色', 'Warm Light')),
      el('option', { value: 'dark', selected: getThemeMode() === 'dark' }, t('护眼深色', 'Dark Mode'))
    );

    const langSel = el('select', {
      className: 'field-input',
      onChange: e => {
        setLanguage(e.target.value);
        window.dispatchEvent(new CustomEvent('fr:rerender'));
        close();
        openSettingsPage(onSessionChanged);
      }
    },
      el('option', { value: 'zh', selected: state.lang === 'zh' }, '简体中文'),
      el('option', { value: 'en', selected: state.lang === 'en' }, 'English')
    );

    // Web Push 状态卡片
    const pushCard = el('div', { className: 'paper-card' });
    const renderPushCard = async () => {
      if (!isLoggedIn()) {
        pushCard.replaceChildren(el('div', { className: 'muted' }, t('登录后可开启消息锁屏推送与库存临期提醒', 'Sign in to configure push & expiry alerts')));
        return;
      }
      let localSub = null;
      try {
        if ('serviceWorker' in navigator && 'PushManager' in window) {
          const reg = await navigator.serviceWorker.ready;
          localSub = await reg.pushManager.getSubscription();
        }
      } catch {}
      const active = Boolean(localSub);
      pushCard.replaceChildren(
        el('div', { className: 'row-between' },
          el('div', {},
            el('strong', {}, '🔔 ' + t('离线锁屏消息推送 (Web Push)', 'Lock-Screen Push Notifications')),
            el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '2px' } },
              active
                ? t('已开启：群聊、点菜、开饭与公告板变更将实时推送', 'Enabled on this device')
                : t('iPhone 添加到主屏幕后开启，锁屏也能收家庭群与开饭通知', 'Enable after adding to iPhone Home Screen'))
          ),
          el('button', {
            className: 'btn sm ' + (active ? '' : 'primary'),
            onClick: async () => {
              try {
                const nowOn = await toggleWebPushSubscription(!active);
                toast(nowOn ? t('🎉 已开启本机锁屏推送！', '🎉 Push notifications enabled!') : t('已关闭本机推送', 'Push disabled'));
                renderPushCard();
              } catch (e) { toast(e, 4200); }
            }
          }, active ? t('关闭', 'Disable') : t('开启推送', 'Enable'))
        ),
        active ? el('button', {
          className: 'btn sm tonal', style: { marginTop: '10px' },
          onClick: async () => {
            try {
              await api('/api/push/test', { method: 'POST' });
              toast(t('测试推送已发出，请留意系统通知栏！', 'Test push sent!'));
            } catch (e) { toast(e); }
          }
        }, t('📨 发送一条测试推送', '📨 Send Test Push')) : null
      );
    };
    renderPushCard();

    // 库存临期提醒设置
    const reminderCard = el('div', { className: 'paper-card' });
    if (isLoggedIn()) {
      api('/api/fridge/reminder-settings', { silent401: true }).then(setting => {
        if (!setting) return;
        const enChk = el('input', { type: 'checkbox', checked: setting.enabled !== false });
        const daysInp = el('input', { className: 'field-input', type: 'number', style: { width: '80px' }, value: setting.days_before_expiry ?? 3 });
        const timeInp = el('input', { className: 'field-input', type: 'time', style: { width: '120px' }, value: String(setting.reminder_time || '17:00').slice(0, 5) });
        reminderCard.replaceChildren(
          el('strong', { style: { display: 'block', marginBottom: '8px' } }, '⏰ ' + t('冰箱食材临期提醒', 'Fridge Expiry Reminder')),
          el('label', { className: 'row-center', style: { marginBottom: '8px', fontSize: '14px' } }, enChk, el('span', {}, t('启用临期提醒', 'Enable expiry reminders'))),
          el('div', { className: 'row-center', style: { marginBottom: '10px' } },
            el('span', { className: 'muted', style: { fontSize: '13px' } }, t('提前天数：', 'Days ahead:')), daysInp,
            timeInp
          ),
          el('button', {
            className: 'btn sm primary',
            onClick: async () => {
              try {
                await api('/api/fridge/reminder-settings', {
                  method: 'PUT',
                  body: {
                    ...setting,
                    enabled: enChk.checked,
                    days_before_expiry: Number(daysInp.value) || 3,
                    reminder_time: `${timeInp.value || '17:00'}:00`,
                  }
                });
                toast(t('提醒设置已保存', 'Reminder settings saved'));
              } catch (e) { toast(e); }
            }
          }, t('保存提醒设置', 'Save'))
        );
      }).catch(() => reminderCard.remove());
    }

    // 数据备份与账号安全
    const sysCard = el('div', { className: 'paper-card' },
      isLoggedIn() ? el('button', {
        className: 'btn', style: { width: '100%', marginBottom: '8px' },
        onClick: async () => {
          try {
            toast(t('正在生成个人数据备份…', 'Generating HTML backup…'));
            const res = await fetch('/api/backup/export', {
              headers: {
                Authorization: 'Bearer ' + state.token,
                'Accept-Language': state.lang === 'en' ? 'en' : 'zh-CN',
              }
            });
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const blob = await res.blob();
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = `family-recipes-backup-${new Date().toISOString().slice(0, 10)}.html`;
            a.click();
            URL.revokeObjectURL(a.href);
          } catch (e) { toast(e); }
        }
      }, '📦 ' + t('导出个人数据单文件备份 (HTML)', 'Export Personal Data Backup (HTML)')) : null,
      isLoggedIn() ? el('button', {
        className: 'btn', style: { width: '100%', marginBottom: '8px' },
        onClick: () => openChangePasswordSheet()
      }, '🔒 ' + t('修改登录密码', 'Change Password')) : null,
      el('div', { className: 'muted', style: { fontSize: '12px', lineHeight: '1.6', marginTop: '6px' } },
        t('家肴 FamilyRecipes v1.3.3 · 核心菜谱、共享厨房与协作菜单完全免费无上限；云端 AI 识图与菜谱文字整理设有每日免费硬上限（每日最多 8 次或 50,000 Tokens，含最多 3 次拍图识别，次日 00:00 自动重置）。',
          'FamilyRecipes v1.3.3 · Core recipes, shared kitchens & meal collaboration are free with no cap. Cloud AI helpers include a daily free hard cap (up to 8 calls or 50,000 tokens/day, resetting at midnight).'))
    );

    body.append(
      el('div', { className: 'section-title' }, t('显示与语言', 'Display & Language')),
      el('div', { className: 'paper-card' },
        el('label', { className: 'field-label', style: { marginTop: '0' } }, t('外观主题', 'Appearance')),
        themeSel,
        el('label', { className: 'field-label' }, t('界面语言', 'Language')),
        langSel
      ),
      el('div', { className: 'section-title' }, t('通知与提醒', 'Notifications & Reminders')),
      pushCard,
      isLoggedIn() ? reminderCard : null,
      el('div', { className: 'section-title' }, t('数据与账号安全', 'Data & Security')),
      sysCard
    );
  });
}

function openChangePasswordSheet() {
  openSheet((panel, close) => {
    const oldInp = el('input', { className: 'field-input', type: 'password', placeholder: t('当前原密码', 'Current password') });
    const newInp = el('input', { className: 'field-input', type: 'password', placeholder: t('新密码（至少6位，含字母/数字/符号中两种）', 'New password (min 6 chars)') });
    const cfmInp = el('input', { className: 'field-input', type: 'password', placeholder: t('确认新密码', 'Confirm new password') });
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('修改密码', 'Change Password')),
      oldInp,
      el('div', { style: { height: '8px' } }), newInp,
      el('div', { style: { height: '8px' } }), cfmInp,
      el('button', {
        className: 'btn primary', style: { width: '100%', marginTop: '12px' },
        onClick: async () => {
          if (!oldInp.value || !newInp.value) return;
          if (newInp.value !== cfmInp.value) { toast(t('两次输入的新密码不一致', 'Passwords do not match')); return; }
          try {
            const res = await api('/api/auth/password', {
              method: 'PUT',
              body: { old_password: oldInp.value, new_password: newInp.value }
            });
            if (res?.token) {
              state.token = res.token;
              clearSession(true);
            }
            toast(t('密码修改成功，请使用新密码登录', 'Password changed'));
            close();
          } catch (e) { toast(e); }
        }
      }, t('确认修改', 'Update Password'))
    );
  });
}
