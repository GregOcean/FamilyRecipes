import {
  state, t, api, el, toast, openSheet, openOverlay
} from './api.js';
import { openRecipeDetail } from './recipes.js';

const PENS = [
  { key: 'charcoal', color: '#2F3136', zh: '炭黑', en: 'Black' },
  { key: 'terracotta', color: '#B84A32', zh: '陶红', en: 'Red' },
  { key: 'amber', color: '#B87314', zh: '琥珀', en: 'Amber' },
  { key: 'forest', color: '#2D6E46', zh: '松绿', en: 'Green' },
  { key: 'indigo', color: '#33538C', zh: '靛蓝', en: 'Blue' },
];

const SLOTS = [
  { db: '早餐', emoji: '☀️', zh: '早餐', en: 'Breakfast', shortZh: '早', shortEn: 'B' },
  { db: '午餐', emoji: '🌤️', zh: '午餐', en: 'Lunch', shortZh: '午', shortEn: 'L' },
  { db: '晚餐', emoji: '🌙', zh: '晚餐', en: 'Dinner', shortZh: '晚', shortEn: 'D' },
  { db: '夜宵', emoji: '✨', zh: '夜宵', en: 'Late-night', shortZh: '夜', shortEn: 'N' },
];

function canonicalSlot(raw) {
  const s = (raw || '').trim().toLowerCase();
  if (s === '早餐' || s === 'breakfast') return '早餐';
  if (s === '午餐' || s === 'lunch') return '午餐';
  if (s === '晚餐' || s === 'dinner') return '晚餐';
  if (['夜宵', '加餐', 'late-night', 'latenight', 'snack'].includes(s)) return '夜宵';
  return '';
}

function slotMeta(raw) {
  const c = canonicalSlot(raw);
  return SLOTS.find(x => x.db === c) || null;
}

function localDateStr(offsetDays = 0) {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function formatDayLabel(dateStr, compact = false) {
  const today = localDateStr(0);
  const tomorrow = localDateStr(1);
  const [, mm, dd] = dateStr.split('-');
  const d = new Date(dateStr + 'T00:00:00');
  const wkZh = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][d.getDay()];
  const wkEn = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'][d.getDay()];
  if (dateStr === today) return compact ? t('今天', 'Today') : t(`今天 · ${Number(mm)}/${Number(dd)} ${wkZh}`, `Today · ${mm}/${dd} ${wkEn}`);
  if (dateStr === tomorrow) return compact ? t(`明天 ${Number(mm)}/${Number(dd)}`, `Tmr ${mm}/${dd}`) : t(`明天 · ${Number(mm)}/${Number(dd)} ${wkZh}`, `Tomorrow · ${mm}/${dd}`);
  return compact ? `${Number(mm)}/${Number(dd)} ${state.lang === 'en' ? wkEn : wkZh}` : `${dateStr} ${state.lang === 'en' ? wkEn : wkZh}`;
}

function renderStyledMemoNodes(content, spansJson, fallbackPenKey) {
  if (!content) return [el('span', { className: 'memo-placeholder' }, t('点击写下家里备忘：比如“记得泡香菇”“牛奶快喝完了”…', 'Tap to write family notes on the fridge board…'))];
  const fallback = PENS.find(p => p.key === fallbackPenKey)?.key || 'charcoal';
  const chars = [...content];
  const penPerChar = new Array(chars.length).fill(fallback);
  try {
    const arr = JSON.parse(spansJson || '[]');
    if (Array.isArray(arr)) {
      for (const sp of arr) {
        const s = Math.max(0, Math.min(chars.length, Number(sp.s || 0)));
        const e = Math.max(0, Math.min(chars.length, Number(sp.e || 0)));
        const pk = PENS.some(p => p.key === sp.p) ? sp.p : fallback;
        for (let i = s; i < e; i++) penPerChar[i] = pk;
      }
    }
  } catch {}
  const nodes = [];
  let i = 0;
  while (i < chars.length) {
    const pk = penPerChar[i];
    let j = i + 1;
    while (j < chars.length && penPerChar[j] === pk) j++;
    nodes.push(el('span', { className: `pen-${pk}` }, chars.slice(i, j).join('')));
    i = j;
  }
  return nodes;
}

const mealPageState = {
  meals: [],
  memo: { content: '', spans_json: '[]', pen_key: 'charcoal' },
  activePen: 'charcoal',
  listFilter: 'all', // all | order | prep | cooked
};

export async function renderMealsTab(container, { onJumpStock } = {}) {
  const isList = state.mealTab === 'list';
  container.classList.toggle('no-scroll', !isList);
  container.replaceChildren();

  if (!state.kitchenId) {
    container.appendChild(el('div', { className: 'empty-box' }, t('正在连接厨房…', 'Loading kitchen…')));
    return;
  }

  async function reloadAll() {
    try {
      const [meals, memo] = await Promise.all([
        api(`/api/meals?kitchenId=${state.kitchenId}`),
        api(`/api/kitchens/${state.kitchenId}/memo`),
      ]);
      mealPageState.meals = Array.isArray(meals) ? meals : [];
      mealPageState.memo = memo || { content: '', spans_json: '[]', pen_key: 'charcoal' };
      if (memo?.pen_key && PENS.some(p => p.key === memo.pen_key)) {
        mealPageState.activePen = memo.pen_key;
      }
      draw();
    } catch (e) {
      toast(e);
    }
  }

  function draw() {
    container.replaceChildren();
    if (state.mealTab === 'list') {
      container.classList.remove('no-scroll');
      drawPrepListView();
    } else {
      container.classList.add('no-scroll');
      drawFridgeDoorView();
    }
  }

  function drawFridgeDoorView() {
    // 按 (date, canonicalSlot) 索引最近7天贴纸
    const byDaySlot = new Map();
    for (const m of mealPageState.meals) {
      if (!m.dishes || !m.dishes.length || !m.meal_date) continue;
      const d = String(m.meal_date).slice(0, 10);
      const sl = canonicalSlot(m.meal) || '晚餐';
      const key = `${d}|${sl}`;
      if (!byDaySlot.has(key)) byDaySlot.set(key, m);
    }

    const buildChip = (dateStr, slMeta, m, tiny = false) => {
      const allCooked = (m.dishes || []).length > 0 && m.dishes.every(d => d.cooked);
      const statusDot = allCooked ? '✓' : m.kind === 'prep' ? '🧑‍🍳' : '';
      const dishNames = (m.dishes || []).map(d => d.name).join('、');
      return el('div', {
        className: `sticker-chip slot-${slMeta.db}${tiny ? ' tiny' : ''}${allCooked ? ' cooked' : ''}`,
        onClick: e => {
          e.stopPropagation();
          openStickerDetailSheet(m, reloadAll);
        }
      },
        el('div', { className: 'sticker-top' },
          el('span', {}, `${slMeta.emoji}${state.lang === 'en' ? slMeta.shortEn : slMeta.shortZh}`),
          statusDot ? el('span', {}, statusDot) : null
        ),
        el('div', { className: 'sticker-dishes' }, dishNames)
      );
    };

    const todayStr = localDateStr(0);
    const todayMeals = SLOTS.map(s => [s, byDaySlot.get(`${todayStr}|${s.db}`)]).filter(([, m]) => Boolean(m));
    const todayCol = el('div', {
      className: 'today-col',
      onClick: () => {
        const free = SLOTS.find(s => !byDaySlot.has(`${todayStr}|${s.db}`)) || SLOTS[2];
        openStickerComposer({ dateStr: todayStr, slot: free.db, onSaved: reloadAll });
      }
    },
      el('div', { className: 'day-head today' },
        el('span', {}, formatDayLabel(todayStr, true)),
        el('span', { style: { color: 'var(--primary)' } }, '＋')
      ),
      todayMeals.length
        ? todayMeals.map(([s, m]) => buildChip(todayStr, s, m, false))
        : el('div', { className: 'muted', style: { flex: '1', display: 'grid', placeItems: 'center', fontSize: '12px', textAlign: 'center', fontFamily: 'var(--hand-font)' } },
          t('点此贴上\n今天吃什么', 'Tap to stick\ntoday’s meals'))
    );

    const futureGrid = el('div', { className: 'future-grid' });
    for (let offset = 1; offset <= 6; offset++) {
      const dStr = localDateStr(offset);
      const dayEntries = SLOTS.map(s => [s, byDaySlot.get(`${dStr}|${s.db}`)]).filter(([, m]) => Boolean(m));
      futureGrid.appendChild(el('div', {
        className: 'future-cell' + (dayEntries.length ? ' has-meal' : ''),
        onClick: () => {
          const free = SLOTS.find(s => !byDaySlot.has(`${dStr}|${s.db}`)) || SLOTS[2];
          openStickerComposer({ dateStr: dStr, slot: free.db, onSaved: reloadAll });
        }
      },
        el('div', { className: 'day-head' },
          el('span', {}, formatDayLabel(dStr, true)),
          dayEntries.length < 4 ? el('span', {}, '＋') : null
        ),
        ...dayEntries.slice(0, 3).map(([s, m]) => buildChip(dStr, s, m, true))
      ));
    }

    const upperDoor = el('section', { className: 'fridge-door upper' },
      el('div', { className: 'door-header' },
        el('div', { className: 'door-zone-badge' }, '🧊 ' + t('冷藏门 · 七日点菜贴纸', 'CHILL DOOR · 7-DAY MEALS')),
        el('div', { className: 'row-center', style: { gap: '4px' } },
          el('button', {
            className: 'magnet-pill',
            onClick: () => { state.mealTab = 'list'; window.dispatchEvent(new CustomEvent('fr:header-refresh')); draw(); }
          }, t('📋 备菜单', '📋 Prep List')),
          el('button', {
            className: 'magnet-pill',
            onClick: () => openStickerComposer({ dateStr: todayStr, onSaved: reloadAll })
          }, t('＋ 贴新餐', '＋ Stick'))
        )
      ),
      el('div', { className: 'door-body-with-handle' },
        el('div', { className: 'week-board' }, todayCol, futureGrid),
        el('button', {
          className: 'fridge-handle',
          title: t('拉开查看冷藏室库存', 'Open Chill Stock'),
          onClick: () => onJumpStock && onJumpStock('冷藏')
        }, '|||')
      )
    );

    const memo = mealPageState.memo;
    const lowerDoor = el('section', { className: 'fridge-door lower' },
      el('div', { className: 'door-header' },
        el('div', { className: 'door-zone-badge' }, '❄️ ' + t('冷冻门 · 手写家庭公告板', 'FREEZER DOOR · FAMILY BOARD')),
        el('span', { className: 'muted', style: { fontSize: '11px' } }, t('点击白板手写留言', 'Tap board to write'))
      ),
      el('div', { className: 'door-body-with-handle' },
        el('div', { className: 'memo-board', onClick: () => openMemoEditorSheet(reloadAll) },
          el('div', { className: 'memo-content' }, ...renderStyledMemoNodes(memo.content, memo.spans_json, memo.pen_key)),
          el('div', { className: 'marker-tray', onClick: e => e.stopPropagation() },
            ...PENS.map(p => el('button', {
              className: 'marker-pen' + (mealPageState.activePen === p.key ? ' active' : ''),
              style: { '--pen-c': p.color },
              title: t(p.zh, p.en),
              onClick: () => { mealPageState.activePen = p.key; openMemoEditorSheet(reloadAll); }
            }))
          )
        ),
        el('button', {
          className: 'fridge-handle',
          title: t('拉开查看冷冻室库存', 'Open Freezer Stock'),
          onClick: () => onJumpStock && onJumpStock('冷冻')
        }, '|||')
      )
    );

    container.appendChild(el('div', { className: 'fridge-page-wrap' },
      el('div', { className: 'fridge-chassis' },
        upperDoor,
        el('div', { className: 'fridge-seam' }),
        lowerDoor
      )
    ));
  }

  function drawPrepListView() {
    const filterBar = el('div', { className: 'h-strip', style: { paddingTop: '6px' } },
      ...[
        ['all', t('全部', 'All')],
        ['order', t('点菜中', 'Ordering')],
        ['prep', t('备菜中', 'Prepping')],
        ['cooked', t('已做完 ✓', 'Cooked ✓')],
      ].map(([k, lbl]) => el('button', {
        className: 'capsule' + (mealPageState.listFilter === k ? ' solid' : ''),
        onClick: () => { mealPageState.listFilter = k; draw(); }
      }, lbl)),
      el('button', {
        className: 'capsule active',
        onClick: () => openStickerComposer({ dateStr: localDateStr(0), onSaved: reloadAll })
      }, '＋')
    );
    container.appendChild(filterBar);

    const rows = mealPageState.meals
      .filter(m => (m.dishes || []).length > 0)
      .filter(m => {
        const allCooked = m.dishes.every(d => d.cooked);
        if (mealPageState.listFilter === 'order') return !allCooked && m.kind !== 'prep';
        if (mealPageState.listFilter === 'prep') return !allCooked && m.kind === 'prep';
        if (mealPageState.listFilter === 'cooked') return allCooked;
        return true;
      })
      .sort((a, b) => {
        const ca = a.dishes.every(d => d.cooked) ? 1 : 0;
        const cb = b.dishes.every(d => d.cooked) ? 1 : 0;
        if (ca !== cb) return ca - cb;
        return String(a.meal_date || '9999').localeCompare(String(b.meal_date || '9999'));
      });

    if (!rows.length) {
      container.appendChild(el('div', { className: 'empty-box' }, t('当前筛选下还没有菜单贴纸', 'No meal stickers in this filter')));
      return;
    }

    rows.forEach(m => {
      const allCooked = m.dishes.every(d => d.cooked);
      const sl = slotMeta(m.meal);
      const whenText = [
        m.meal_date ? formatDayLabel(String(m.meal_date).slice(0, 10), false) : '',
        sl ? `${sl.emoji}${t(sl.zh, sl.en)}` : (m.title || '')
      ].filter(Boolean).join(' · ');

      const badge = allCooked
        ? el('span', { className: 'reason-badge', style: { background: 'var(--green-soft)', color: 'var(--green)' } }, t('已做完 ✓', 'Cooked ✓'))
        : m.kind === 'prep'
          ? el('span', { className: 'reason-badge', style: { background: 'var(--amber-soft)', color: 'var(--amber)' } },
            m.responder_name ? `${t('备菜中', 'Prepping')} · ${m.responder_name}` : t('备菜中', 'Prepping'))
          : el('span', { className: 'reason-badge' }, t('点菜中', 'Ordering'));

      const card = el('div', { className: 'paper-card' },
        el('div', { className: 'row-between', style: { marginBottom: '8px' } },
          el('strong', { style: { fontSize: '15.5px' } }, whenText),
          badge
        ),
        ...(m.dishes || []).map((dish, idx) => el('div', {
          className: 'row-center',
          style: { padding: '5px 0', borderBottom: '1px dashed var(--outline-soft)' }
        },
          el('input', {
            type: 'checkbox',
            checked: Boolean(dish.cooked),
            onChange: async e => {
              try {
                await api(`/api/meals/${m.id}/dishes/${idx}/cooked`, { method: 'POST', body: { cooked: e.target.checked } });
                reloadAll();
              } catch (err) { toast(err); }
            }
          }),
          el('span', {
            style: {
              flex: '1',
              textDecoration: dish.cooked ? 'line-through' : 'none',
              color: dish.cooked ? 'var(--muted)' : 'var(--ink)',
              cursor: dish.recipe_id ? 'pointer' : 'default'
            },
            onClick: () => dish.recipe_id && openRecipeDetail(dish.recipe_id)
          }, dish.name + (dish.added_by_name && !m.personal_kitchen ? ` · ${dish.added_by_name}` : '')),
          dish.recipe_id ? el('button', { className: 'btn sm', style: { minHeight: '26px', padding: '2px 7px' }, onClick: () => openRecipeDetail(dish.recipe_id) }, '📖') : null
        )),
        (m.shopping || []).length ? el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '6px' } },
          `🛒 ${t('采购进度：', 'Shopping: ')}${m.shopping.filter(s => s.done).length} / ${m.shopping.length}`
        ) : null,
        el('div', { className: 'row-center', style: { justifyContent: 'flex-end', marginTop: '10px', flexWrap: 'wrap' } },
          !allCooked && m.kind !== 'prep' ? el('button', {
            className: 'btn sm',
            onClick: async () => {
              try { await api(`/api/meals/${m.id}/claim-prep`, { method: 'POST' }); toast(t('🧑‍🍳 已认领备菜！', '🧑‍🍳 Claimed prep!')); reloadAll(); } catch (e) { toast(e); }
            }
          }, t('🧑‍🍳 开始备菜', '🧑‍🍳 Start Prep')) : null,
          el('button', {
            className: 'btn sm ' + (allCooked ? '' : 'tonal'),
            onClick: async () => {
              try {
                await api(`/api/meals/${m.id}/complete`, { method: 'POST', body: { cooked: !allCooked } });
                if (!allCooked) toast(t('🍲 已标记整顿做完！', '🍲 Marked meal as cooked!'));
                reloadAll();
              } catch (e) { toast(e); }
            }
          }, allCooked ? t('取消整顿完成', 'Undo cooked') : t('✓ 整顿做完', '✓ All Cooked')),
          el('button', {
            className: 'btn sm',
            onClick: () => openStickerDetailSheet(m, reloadAll)
          }, t('详情 / 加菜', 'Details'))
        )
      );
      container.appendChild(card);
    });
  }

  await reloadAll();
}

function openMemoEditorSheet(onSaved) {
  const orig = mealPageState.memo;
  let curPen = mealPageState.activePen || orig.pen_key || 'charcoal';
  // 解析已有字符颜色数组
  const oldText = orig.content || '';
  let spans = [];
  try { spans = JSON.parse(orig.spans_json || '[]') || []; } catch { spans = []; }

  openSheet((panel, close) => {
    const area = el('textarea', {
      className: `field-textarea pen-${curPen}`,
      style: { minHeight: '160px', fontFamily: 'var(--hand-font)', fontSize: '18px', lineHeight: '1.5' },
      value: oldText,
      placeholder: t('写下给家人的冰箱留言（选中一段文字后点下方彩色马克笔可单独染色）…', 'Write notes on the fridge door (select text & tap a marker to color it)…')
    });

    const tray = el('div', { className: 'row-between', style: { margin: '10px 0 14px' } });
    const drawPens = () => {
      const pInfo = PENS.find(x => x.key === curPen) || PENS[0];
      tray.replaceChildren(
        el('span', { style: { fontSize: '13px', fontWeight: '750', color: pInfo.color } }, `🖊 ${t('当前笔色：' + pInfo.zh, 'Marker: ' + pInfo.en)}`),
        el('div', { className: 'row-center', style: { gap: '8px' } },
          ...PENS.map(p => el('button', {
            style: {
              width: '26px', height: '26px', borderRadius: '13px', background: p.color,
              border: curPen === p.key ? '3px solid var(--ink)' : '2px solid #fff',
              boxShadow: '0 1px 4px rgba(0,0,0,0.2)'
            },
            onClick: () => {
              curPen = p.key;
              mealPageState.activePen = p.key;
              const s = area.selectionStart ?? 0;
              const e = area.selectionEnd ?? 0;
              if (e > s) {
                spans.push({ s, e, p: p.key });
                toast(t(`已将选中文字染为${p.zh}`, `Colored selection ${p.en}`));
              } else {
                area.className = `field-textarea pen-${curPen}`;
              }
              drawPens();
            }
          }))
        )
      );
    };
    drawPens();

    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '8px' } }, t('❄️ 冰箱手写公告板', '❄️ Fridge Bulletin Board')),
      area,
      tray,
      el('div', { className: 'row-center' },
        el('button', { className: 'btn', style: { flex: '1' }, onClick: () => { area.value = ''; spans = []; } }, t('擦除清空', 'Erase All')),
        el('button', {
          className: 'btn primary', style: { flex: '1.5' },
          onClick: async () => {
            const nextContent = area.value.slice(0, 4000);
            const nextSpans = nextContent.length
              ? JSON.stringify(spans.length ? spans : [{ s: 0, e: nextContent.length, p: curPen }])
              : '[]';
            if (nextContent === oldText && nextSpans === (orig.spans_json || '[]') && curPen === orig.pen_key) {
              close();
              return;
            }
            try {
              await api(`/api/kitchens/${state.kitchenId}/memo`, {
                method: 'PUT',
                body: { content: nextContent, spans_json: nextSpans, pen_key: curPen }
              });
              toast(t('公告板已更新', 'Board updated'));
              close();
              if (onSaved) onSaved();
            } catch (e) { toast(e); }
          }
        }, t('贴回冰箱门', 'Save Note'))
      )
    );
    setTimeout(() => area.focus(), 60);
  });
}

function openStickerDetailSheet(meal, onChanged) {
  openSheet((panel, close) => {
    const sl = slotMeta(meal.meal);
    const title = [meal.meal_date ? formatDayLabel(String(meal.meal_date).slice(0, 10), false) : '', sl ? `${sl.emoji}${t(sl.zh, sl.en)}` : meal.title].filter(Boolean).join(' · ');
    const allCooked = (meal.dishes || []).length > 0 && meal.dishes.every(d => d.cooked);

    const dishRows = el('div', { style: { margin: '10px 0' } },
      ...(meal.dishes || []).map((d, idx) => el('div', {
        className: 'row-center',
        style: { padding: '7px 4px', borderBottom: '1px dashed var(--outline)', fontFamily: 'var(--hand-font)', fontSize: '17px' }
      },
        el('input', {
          type: 'checkbox',
          checked: Boolean(d.cooked),
          onChange: async e => {
            try {
              const updated = await api(`/api/meals/${meal.id}/dishes/${idx}/cooked`, { method: 'POST', body: { cooked: e.target.checked } });
              close();
              if (onChanged) onChanged();
              if (updated) openStickerDetailSheet(updated, onChanged);
            } catch (err) { toast(err); }
          }
        }),
        el('span', {
          style: { flex: '1', textDecoration: d.cooked ? 'line-through' : 'none', cursor: d.recipe_id ? 'pointer' : 'default' },
          onClick: () => { if (d.recipe_id) { close(); openRecipeDetail(d.recipe_id); } }
        }, `${idx + 1}. ${d.name}${d.added_by_name && !meal.personal_kitchen ? ` · ${d.added_by_name}` : ''}`),
        d.recipe_id ? el('button', { className: 'btn sm', onClick: () => { close(); openRecipeDetail(d.recipe_id); } }, '📖') : null
      ))
    );

    const shopRows = (meal.shopping || []).length ? el('div', { className: 'paper-card', style: { margin: '0 0 10px' } },
      el('strong', { style: { display: 'block', fontSize: '13.5px', marginBottom: '6px' } }, '🛒 ' + t('本餐采购清单', 'Shopping Checklist')),
      ...meal.shopping.map((sh, sIdx) => el('label', { className: 'row-center', style: { padding: '4px 0', fontSize: '14px' } },
        el('input', {
          type: 'checkbox',
          checked: Boolean(sh.done),
          onChange: async e => {
            meal.shopping[sIdx].done = e.target.checked;
            try {
              await api('/api/meals', { method: 'POST', body: meal });
              if (onChanged) onChanged();
            } catch (err) { toast(err); }
          }
        }),
        el('span', { style: { textDecoration: sh.done ? 'line-through' : 'none' } }, sh.name)
      ))
    ) : null;

    panel.append(
      el('div', { className: 'row-between' },
        el('strong', { style: { fontSize: '18px' } }, title),
        el('button', {
          className: 'btn sm',
          onClick: () => { close(); openStickerComposer({ existingMeal: meal, onSaved: onChanged }); }
        }, t('＋ 加菜 / 编辑', '＋ Edit'))
      ),
      dishRows,
      shopRows,
      el('div', { className: 'row-center', style: { marginTop: '10px' } },
        !allCooked && meal.kind !== 'prep' ? el('button', {
          className: 'btn primary', style: { flex: '1.1' },
          onClick: async () => {
            try { await api(`/api/meals/${meal.id}/claim-prep`, { method: 'POST' }); toast(t('🧑‍🍳 已进入备菜状态！', '🧑‍🍳 Started prep!')); close(); if (onChanged) onChanged(); } catch (e) { toast(e); }
          }
        }, t('🧑‍🍳 开始备菜', '🧑‍🍳 Start Prep')) : null,
        el('button', {
          className: 'btn ' + (allCooked ? '' : 'tonal'), style: { flex: '1' },
          onClick: async () => {
            try {
              await api(`/api/meals/${meal.id}/complete`, { method: 'POST', body: { cooked: !allCooked } });
              if (!allCooked) toast(t('🍲 已标记整顿做完！', '🍲 Marked meal as cooked!'));
              close();
              if (onChanged) onChanged();
            } catch (e) { toast(e); }
          }
        }, allCooked ? t('取消整顿完成', 'Undo') : t('✓ 整顿做完', '✓ All Cooked'))
      ),
      el('div', { className: 'row-center', style: { marginTop: '8px' } },
        el('button', {
          className: 'btn sm', style: { flex: '1' },
          onClick: async () => {
            try {
              const res = await api(`/api/meals/${meal.id}/public-share`, { method: 'POST' });
              const url = location.origin + res.path;
              if (navigator.share) await navigator.share({ title, url });
              else { await navigator.clipboard.writeText(`${title} ${url}`); toast(t('免登录网页采购单链接已复制！', 'Shopping checklist link copied!')); }
            } catch (e) { toast(e); }
          }
        }, t('🔗 分享免登录采购单', '🔗 Share Checklist')),
        el('button', {
          className: 'btn sm danger',
          onClick: async () => {
            if (!confirm(t('揭下并删除这张菜单贴纸吗？', 'Remove this meal sticker?'))) return;
            await api(`/api/meals/${meal.id}`, { method: 'DELETE' });
            toast(t('已揭下贴纸', 'Removed'));
            close();
            if (onChanged) onChanged();
          }
        }, t('揭下', 'Delete'))
      )
    );
  });
}

export async function openMealDetailById(mealId) {
  try {
    const m = await api(`/api/meals/${mealId}`);
    if (m) openStickerDetailSheet(m, () => {
      if (state.activeTab === 'meals') window.dispatchEvent(new CustomEvent('fr:rerender'));
    });
  } catch (e) { toast(e); }
}

export function openStickerComposer({ dateStr, slot, existingMeal = null, prefillRecipe = null, onSaved = null } = {}) {
  if (!state.kitchenId) { toast(t('请先登录', 'Please sign in')); return; }
  let pickedDate = existingMeal?.meal_date ? String(existingMeal.meal_date).slice(0, 10) : (dateStr || localDateStr(0));
  let pickedSlot = canonicalSlot(existingMeal?.meal || slot) || '晚餐';
  const dishes = existingMeal?.dishes ? existingMeal.dishes.map(d => ({ ...d })) : [];
  if (prefillRecipe && !dishes.some(d => d.recipe_id === prefillRecipe.recipe_id)) {
    dishes.push({ recipe_id: prefillRecipe.recipe_id, name: prefillRecipe.name });
  }
  const shopping = existingMeal?.shopping ? existingMeal.shopping.map(s => ({ ...s })) : [];

  openSheet((panel, close) => {
    const dateInp = el('input', { className: 'field-input', type: 'date', value: pickedDate, onChange: e => { pickedDate = e.target.value; } });
    const slotRow = el('div', { className: 'row-center', style: { margin: '8px 0' } });
    const dishList = el('div');
    const customDishInp = el('input', { className: 'field-input', placeholder: t('手写输入菜名（如：清炒时蔬）回车添加', 'Type dish name & tap Add') });
    const shopInp = el('input', { className: 'field-input', placeholder: t('添加待买食材（如：小葱 1把）', 'Add shopping item') });
    const shopList = el('div');

    const drawSlots = () => {
      slotRow.replaceChildren(...SLOTS.map(s => el('button', {
        className: 'capsule' + (pickedSlot === s.db ? ' solid' : ''),
        style: { flex: '1' },
        onClick: () => { pickedSlot = s.db; drawSlots(); }
      }, `${s.emoji} ${t(s.zh, s.en)}`)));
    };

    const drawDishes = () => {
      dishList.replaceChildren(...dishes.map((d, idx) => el('div', {
        className: 'row-between',
        style: { padding: '6px 8px', background: 'var(--surface)', border: '1px solid var(--outline)', borderRadius: '10px', marginBottom: '5px' }
      },
        el('span', {}, `${d.recipe_id ? '📖 ' : ''}${d.name}`),
        el('button', { className: 'btn sm danger', style: { minHeight: '26px', padding: '2px 8px' }, onClick: () => { dishes.splice(idx, 1); drawDishes(); } }, '✕')
      )));
    };

    const drawShop = () => {
      shopList.replaceChildren(...shopping.map((s, idx) => el('div', {
        className: 'row-between',
        style: { padding: '4px 8px', fontSize: '13.5px' }
      },
        el('span', {}, `🛒 ${s.name}`),
        el('button', { className: 'btn sm', style: { minHeight: '24px', padding: '1px 7px' }, onClick: () => { shopping.splice(idx, 1); drawShop(); } }, '✕')
      )));
    };

    const addCustomDish = () => {
      const nm = customDishInp.value.trim();
      if (!nm) return;
      dishes.push({ name: nm });
      customDishInp.value = '';
      drawDishes();
    };
    customDishInp.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); addCustomDish(); } });

    const openQuickRecipePicker = () => {
      openSheet((p2, c2) => {
        const qInp = el('input', { className: 'field-input', placeholder: t('搜索菜谱库选菜…', 'Search recipes to pick…') });
        const resBox = el('div', { style: { marginTop: '8px', maxHeight: '260px', overflowY: 'auto' } });
        const runSearch = async () => {
          const data = await api(`/api/recipes/browse?scope=discovery&keyword=${encodeURIComponent(qInp.value.trim())}&page=1${state.kitchenId ? '&kitchenId=' + state.kitchenId : ''}`);
          const list = data?.list || data?.items || [];
          resBox.replaceChildren(...list.map(r => el('div', {
            className: 'paper-card', style: { margin: '0 0 6px', cursor: 'pointer' },
            onClick: () => {
              if (!dishes.some(d => d.recipe_id === r.id)) dishes.push({ recipe_id: r.id, name: r.name });
              drawDishes();
              c2();
            }
          }, el('strong', {}, r.name), r.ingredient_preview ? el('div', { className: 'muted', style: { fontSize: '12px' } }, r.ingredient_preview) : null)));
        };
        qInp.addEventListener('input', runSearch);
        p2.append(el('strong', { style: { display: 'block', marginBottom: '8px' } }, t('从菜谱中选菜', 'Pick from Recipes')), qInp, resBox);
        runSearch();
      });
    };

    drawSlots();
    drawDishes();
    drawShop();

    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '8px' } }, existingMeal ? t('编辑菜单贴纸', 'Edit Meal Sticker') : t('贴一张点菜贴纸', 'New Meal Sticker')),
      dateInp,
      slotRow,
      el('div', { className: 'row-between', style: { margin: '8px 0 5px' } },
        el('span', { className: 'field-label', style: { margin: '0' } }, t('想吃的菜', 'Dishes')),
        el('button', { className: 'btn sm tonal', onClick: openQuickRecipePicker }, t('📖 从菜谱库选菜', '📖 Pick Recipe'))
      ),
      dishList,
      el('div', { className: 'row-center', style: { marginBottom: '8px' } },
        customDishInp,
        el('button', { className: 'btn sm', onClick: addCustomDish }, t('添加', 'Add'))
      ),
      el('div', { className: 'field-label' }, t('顺带采购清单（选填）', 'Shopping Items (optional)')),
      shopList,
      el('div', { className: 'row-center', style: { marginBottom: '12px' } },
        shopInp,
        el('button', {
          className: 'btn sm',
          onClick: () => { if (shopInp.value.trim()) { shopping.push({ name: shopInp.value.trim(), done: false }); shopInp.value = ''; drawShop(); } }
        }, t('加采购', 'Add'))
      ),
      el('button', {
        className: 'btn primary', style: { width: '100%' },
        onClick: async () => {
          if (customDishInp.value.trim()) addCustomDish();
          if (!dishes.length) { toast(t('请至少添加一道菜', 'Please add at least one dish')); return; }
          try {
            await api('/api/meals', {
              method: 'POST',
              body: {
                id: existingMeal?.id || undefined,
                revision: existingMeal?.revision,
                kitchen_id: state.kitchenId,
                kind: existingMeal?.kind || (shopping.length ? 'prep' : 'order'),
                title: `${pickedDate} ${pickedSlot}`,
                meal_date: pickedDate,
                meal: pickedSlot,
                dishes,
                shopping,
                merge_only: !existingMeal,
              }
            });
            toast(t('已贴到冰箱门上！', 'Stuck onto fridge door!'));
            close();
            if (onSaved) onSaved();
          } catch (e) { toast(e); }
        }
      }, t('贴上冰箱门', 'Stick on Fridge'))
    );
  });
}
