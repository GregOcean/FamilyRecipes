import {
  state, t, api, el, toast, mediaUrl, isLoggedIn,
  openSheet, openOverlay, showFullPhoto, pickImageFile, uploadPhotoFile
} from './api.js';
import { openStickerComposer } from './meals.js';
import { recordBrowseHistory } from './drawer_pages.js';

const feedState = {
  sources: '',
  scene: '',
  likedUserIds: new Set(),
  likeMatchMode: 'any', // any | all
  likeMembers: [],
  viewMode: localStorage.getItem('fr_pwa_recipe_view') || 'grid',
  seed: '0',
  page: 1,
  total: 0,
  rows: [],
  loading: false,
};

function requireLoginOrGoProfile() {
  if (isLoggedIn()) return true;
  toast(t('请先登录账号', 'Please sign in first'));
  window.dispatchEvent(new CustomEvent('fr:navigate', { detail: { tab: 'profile' } }));
  return false;
}

function memberDisplayName(m) {
  return (m?.nickname && m.nickname.trim()) || m?.username || `#${m?.id}`;
}

export function searchRecipesByKeyword(kw) {
  state.recipeQuery = (kw || '').trim();
  feedState.page = 1;
  window.dispatchEvent(new CustomEvent('fr:navigate', { detail: { tab: 'recipes' } }));
}

export async function openRecipeSearchSheet(onApplied) {
  const histKey = 'fr_pwa_search_history';
  const readHist = () => {
    try { return JSON.parse(localStorage.getItem(histKey) || '[]'); } catch { return []; }
  };
  const saveHist = q => {
    if (!q) return;
    const next = [q, ...readHist().filter(x => x !== q)].slice(0, 6);
    localStorage.setItem(histKey, JSON.stringify(next));
  };

  openSheet((panel, close) => {
    const inp = el('input', {
      className: 'field-input',
      type: 'search',
      value: state.recipeQuery,
      placeholder: t('搜菜名、食材或 #标签…', 'Search dish, ingredient, or #tag…'),
    });
    const apply = q => {
      const clean = (q || '').trim();
      if (clean) saveHist(clean);
      state.recipeQuery = clean;
      feedState.page = 1;
      close();
      if (onApplied) onApplied();
    };
    inp.addEventListener('keydown', e => {
      if (e.key === 'Enter') apply(inp.value);
    });

    const hintsBox = el('div', { style: { marginTop: '12px' } });
    const recent = readHist();
    const recentBox = el('div', { style: { marginTop: '10px' } });
    if (recent.length) {
      recentBox.append(
        el('div', { className: 'field-label' }, t('最近搜过', 'Recent searches')),
        el('div', { className: 'h-strip', style: { padding: '4px 0' } },
          recent.map(r => el('button', { className: 'capsule', onClick: () => apply(r) }, r))
        )
      );
    }

    const row = el('div', { className: 'row-center' },
      inp,
      el('button', { className: 'btn primary sm', style: { minHeight: '40px' }, onClick: () => apply(inp.value) }, t('搜索', 'Search')),
      state.recipeQuery ? el('button', { className: 'btn sm', style: { minHeight: '40px' }, onClick: () => apply('') }, t('清空', 'Clear')) : null
    );

    panel.append(
      el('strong', { style: { display: 'block', fontSize: '17px', marginBottom: '10px' } }, t('搜索菜谱', 'Search Recipes')),
      row,
      hintsBox,
      recentBox
    );
    setTimeout(() => inp.focus(), 60);

    const kParam = isLoggedIn() && state.kitchenId ? `?kitchenId=${state.kitchenId}` : '';
    api(`/api/recipes/search-hints${kParam}`, { silent401: true }).then(hints => {
      if (!Array.isArray(hints) || !hints.length) return;
      hintsBox.replaceChildren(
        el('div', { className: 'field-label' }, t('✨ 灵感与冰箱现材', '✨ Fridge & Inspirations')),
        el('div', { style: { display: 'flex', flexWrap: 'wrap', gap: '6px', marginTop: '4px' } },
          hints.map(h => el('button', { className: 'capsule', onClick: () => apply(h.query) }, h.label))
        )
      );
    }).catch(() => {});
  });
}

function openSourceFilterSheet(onApply) {
  if (!requireLoginOrGoProfile()) return;
  const choices = [
    ['created', t('我创建的', 'Created by me')],
    ['known', t('我会做的', 'I can cook')],
    ['favorites', t('我的收藏', 'Favorites')],
    ['shared', t('家人分享', 'Family shared')],
  ];
  const selected = new Set(feedState.sources.split(',').filter(Boolean));
  openSheet((panel, close) => {
    const listBox = el('div', { style: { display: 'flex', flexDirection: 'column', gap: '6px', margin: '10px 0 14px' } });
    const renderRows = () => {
      listBox.replaceChildren(...choices.map(([key, label]) => {
        const on = selected.has(key);
        return el('div', {
          className: 'paper-card',
          style: {
            margin: '0', display: 'flex', justifyContent: 'space-between', alignItems: 'center',
            background: on ? 'var(--pale)' : 'var(--surface)', borderColor: on ? 'var(--primary)' : 'var(--outline)'
          },
          onClick: () => {
            if (on) selected.delete(key); else selected.add(key);
            renderRows();
          }
        }, el('strong', {}, label), el('span', { style: { color: 'var(--primary-dark)', fontWeight: '800' } }, on ? '✓' : ''));
      }));
    };
    renderRows();
    panel.append(
      el('strong', { style: { fontSize: '18px' } }, t('菜谱来源', 'Recipe Source')),
      listBox,
      el('div', { className: 'row-center' },
        el('button', {
          className: 'btn', style: { flex: '1' },
          onClick: () => { feedState.sources = ''; feedState.page = 1; close(); onApply(); }
        }, t('全部来源', 'All sources')),
        el('button', {
          className: 'btn primary', style: { flex: '1.2' },
          onClick: () => { feedState.sources = [...selected].join(','); feedState.page = 1; close(); onApply(); }
        }, t('确定', 'Apply'))
      )
    );
  });
}

function openFamilyLikesSheet(onApply) {
  const members = feedState.likeMembers;
  if (!members.length) return;
  const pending = new Set(feedState.likedUserIds);
  let pendingMode = feedState.likeMatchMode;

  openSheet((panel, close) => {
    const modeWrap = el('div');
    const listWrap = el('div', { style: { display: 'flex', flexDirection: 'column', gap: '6px', maxHeight: '260px', overflowY: 'auto', marginBottom: '12px' } });

    const drawMode = () => {
      modeWrap.replaceChildren(
        el('div', { className: 'seg-switch', style: { width: '100%', height: '38px', marginBottom: '5px' } },
          el('button', {
            className: pendingMode === 'any' ? 'active' : '', style: { flex: '1' },
            onClick: () => { pendingMode = 'any'; drawMode(); }
          }, t('任一爱吃（并集）', 'Any likes (Union)')),
          el('button', {
            className: pendingMode === 'all' ? 'active' : '', style: { flex: '1' },
            onClick: () => { pendingMode = 'all'; drawMode(); }
          }, t('共同爱吃（交集）', 'All like (Common)'))
        ),
        el('div', { className: 'field-desc', style: { marginBottom: '10px' } },
          pendingMode === 'all'
            ? t('交集：仅展示勾选成员全部都爱吃的共同菜谱', 'Common: Only dishes loved by every selected member')
            : t('并集：勾选成员中任意一人爱吃即展示（适合凑一桌菜）', 'Union: Dishes loved by at least one selected member')
        )
      );
    };

    const drawList = () => {
      listWrap.replaceChildren(...members.map(m => {
        const on = pending.has(m.id);
        const nm = m.id === state.userId ? `${memberDisplayName(m)} (${t('我', 'Me')})` : memberDisplayName(m);
        return el('div', {
          className: 'paper-card',
          style: {
            margin: '0', display: 'flex', alignItems: 'center', justifyContent: 'space-between',
            background: on ? 'var(--pale)' : 'var(--surface)', borderColor: on ? 'var(--primary)' : 'var(--outline)'
          },
          onClick: () => {
            if (on) pending.delete(m.id); else pending.add(m.id);
            drawList();
          }
        },
          el('strong', {}, nm),
          el('div', { className: 'row-center' },
            el('span', { style: { color: 'var(--primary-dark)', fontSize: '12.5px', fontWeight: '700' } }, `♥ ${m.like_count ?? m.likeCount ?? 0}`),
            el('span', { style: { width: '20px', textAlign: 'center', fontWeight: '800', color: 'var(--primary)' } }, on ? '☑' : '☐')
          )
        );
      }));
    };

    drawMode();
    drawList();

    panel.append(
      el('div', { className: 'row-between', style: { marginBottom: '10px' } },
        el('strong', { style: { fontSize: '18px' } }, t('❤️ 按家人喜好筛选', '❤️ Filter by Family Likes')),
        el('button', {
          className: 'btn sm tonal',
          onClick: () => { members.forEach(m => pending.add(m.id)); drawList(); }
        }, t('全选家人', 'Select all'))
      ),
      modeWrap,
      listWrap,
      el('div', { className: 'row-center' },
        el('button', {
          className: 'btn', style: { flex: '1' },
          onClick: () => {
            feedState.likedUserIds.clear();
            feedState.likeMatchMode = 'any';
            feedState.page = 1;
            close();
            onApply();
          }
        }, t('不限喜好', 'No filter')),
        el('button', {
          className: 'btn primary', style: { flex: '1.3' },
          onClick: () => {
            feedState.likedUserIds = new Set(pending);
            feedState.likeMatchMode = pendingMode;
            feedState.page = 1;
            close();
            onApply();
          }
        }, t('确定筛选', 'Apply'))
      )
    );
  });
}

export async function renderRecipesTab(container) {
  container.classList.remove('no-scroll');
  container.replaceChildren();

  const strip = el('div', { className: 'h-strip' });
  const toolbar = el('div', { className: 'feed-toolbar' });
  const listHost = el('div');
  const moreWrap = el('div', { style: { textAlign: 'center', padding: '8px 16px 20px' } });
  container.append(strip, toolbar, listHost, moreWrap);

  async function refreshLikeMembers() {
    if (!isLoggedIn() || !state.kitchenId) {
      feedState.likeMembers = [];
      return;
    }
    try {
      const list = await api(`/api/recipes/group-likes?kitchenId=${state.kitchenId}`, { silent401: true });
      feedState.likeMembers = Array.isArray(list) ? list : [];
      const valid = new Set(feedState.likeMembers.map(m => m.id));
      for (const uid of [...feedState.likedUserIds]) {
        if (!valid.has(uid)) feedState.likedUserIds.delete(uid);
      }
    } catch {
      feedState.likeMembers = [];
    }
  }

  function renderStrip() {
    strip.replaceChildren();
    const srcMap = {
      created: t('我创建的', 'Mine'),
      known: t('我会做', 'Known'),
      favorites: t('收藏', 'Favorites'),
      shared: t('家人分享', 'Shared'),
    };
    const activeSrcs = feedState.sources.split(',').filter(Boolean);
    const srcLabel = activeSrcs.length === 0
      ? t('全部来源', 'All sources')
      : activeSrcs.length === 1 ? srcMap[activeSrcs[0]] : t(`已选${activeSrcs.length}项`, `${activeSrcs.length} sources`);
    strip.appendChild(el('button', {
      className: 'capsule' + (activeSrcs.length ? ' active' : ''),
      onClick: () => openSourceFilterSheet(() => { renderStrip(); loadFeed(false); })
    }, `${srcLabel} ▾`));

    if (feedState.likeMembers.length > 0) {
      const activeM = feedState.likeMembers.filter(m => feedState.likedUserIds.has(m.id));
      const isCommon = feedState.likeMatchMode === 'all';
      let likeText = t('❤️ 家人喜好 ▾', '❤️ Family likes ▾');
      if (activeM.length === 1) {
        likeText = `❤️ ${memberDisplayName(activeM[0])} ▾`;
      } else if (activeM.length >= 2 && activeM.length === feedState.likeMembers.length) {
        likeText = (isCommon ? t('❤️ 全家共同爱吃', '❤️ All members like') : t('❤️ 全家任一爱吃', '❤️ Any member likes')) + ' ▾';
      } else if (activeM.length === 2) {
        likeText = `❤️ ${memberDisplayName(activeM[0])}${isCommon ? ' & ' : ' / '}${memberDisplayName(activeM[1])} ▾`;
      } else if (activeM.length > 2) {
        likeText = (isCommon ? t(`❤️ ${activeM.length}人共同爱吃`, `❤️ Common to ${activeM.length}`) : t(`❤️ ${activeM.length}人任一爱吃`, `❤️ Any of ${activeM.length}`)) + ' ▾';
      }
      strip.appendChild(el('button', {
        className: 'capsule' + (activeM.length ? ' active' : ''),
        onClick: () => openFamilyLikesSheet(() => { renderStrip(); loadFeed(false); })
      }, likeText));
    }

    [
      ['fridge', t('🧊 冰箱有材', '🧊 In fridge')],
      ['quick', t('⚡ 快手家常', '⚡ Quick meals')],
      ['nostalgia', t('🍲 久未翻牌', '🍲 Nostalgia')],
    ].forEach(([key, label]) => {
      const on = feedState.scene === key;
      strip.appendChild(el('button', {
        className: 'capsule' + (on ? ' solid' : ''),
        onClick: () => {
          if ((key === 'fridge' || key === 'nostalgia') && !requireLoginOrGoProfile()) return;
          feedState.scene = on ? '' : key;
          feedState.page = 1;
          renderStrip();
          loadFeed(false);
        }
      }, label));
    });

    strip.appendChild(el('button', {
      className: 'capsule',
      onClick: () => {
        feedState.seed = Math.random().toString(36).slice(2, 10);
        feedState.page = 1;
        loadFeed(false);
      }
    }, t('🎲 换一批', '🎲 Shuffle')));
  }

  function renderCards() {
    const countText = feedState.total > 0 ? t(`共 ${feedState.total} 道菜谱`, `${feedState.total} recipes`) : '';
    toolbar.replaceChildren(
      el('span', {}, countText),
      el('div', { className: 'seg-switch', style: { height: '28px' } },
        el('button', {
          className: feedState.viewMode === 'grid' ? 'active' : '',
          onClick: () => { feedState.viewMode = 'grid'; localStorage.setItem('fr_pwa_recipe_view', 'grid'); renderCards(); }
        }, t('图卡', 'Cards')),
        el('button', {
          className: feedState.viewMode === 'list' ? 'active' : '',
          onClick: () => { feedState.viewMode = 'list'; localStorage.setItem('fr_pwa_recipe_view', 'list'); renderCards(); }
        }, t('列表', 'List'))
      )
    );

    listHost.replaceChildren();
    moreWrap.replaceChildren();

    if (!feedState.rows.length) {
      const isCommonEmpty = feedState.likedUserIds.size >= 2 && feedState.likeMatchMode === 'all';
      const msg = isCommonEmpty
        ? t('所选家人暂时没有共同标过「爱吃」的菜谱，可试试切换为「任一爱吃（并集）」～', 'No common favorites yet — try switching to Any likes (Union)!')
        : feedState.scene === 'fridge'
          ? t('当前厨房还没有登记生鲜食材，去「库存」随手记两样或拍张小票就能智能配菜～', 'No fresh ingredients in this kitchen yet — add items in Stock!')
          : t('没有找到匹配的菜谱', 'No matching recipes found');
      const box = el('div', { className: 'empty-box' }, el('p', {}, msg));
      if (isCommonEmpty) {
        box.appendChild(el('button', {
          className: 'btn sm tonal', style: { marginRight: '8px' },
          onClick: () => { feedState.likeMatchMode = 'any'; renderStrip(); loadFeed(false); }
        }, t('切换为任一爱吃（并集）', 'Switch to Union')));
      }
      if (feedState.scene === 'fridge') {
        box.appendChild(el('button', {
          className: 'btn sm primary',
          onClick: () => window.dispatchEvent(new CustomEvent('fr:navigate', { detail: { tab: 'stock' } }))
        }, t('去冰箱库存添加', 'Go to Stock')));
      } else if (feedState.scene || feedState.sources || state.recipeQuery || feedState.likedUserIds.size) {
        box.appendChild(el('button', {
          className: 'btn sm',
          onClick: () => {
            feedState.scene = ''; feedState.sources = ''; state.recipeQuery = '';
            feedState.likedUserIds.clear();
            window.dispatchEvent(new CustomEvent('fr:header-refresh'));
            renderStrip();
            loadFeed(false);
          }
        }, t('查看全部菜谱', 'Browse all')));
      }
      listHost.appendChild(box);
      return;
    }

    if (feedState.viewMode === 'list') {
      feedState.rows.forEach(r => {
        const cover = mediaUrl(r.cover_image || r.coverImage);
        const reason = r.recommend_reason || r.recommendReason;
        const ing = r.ingredient_preview || r.ingredientPreview || '';
        listHost.appendChild(el('div', {
          className: 'recipe-list-row',
          onClick: () => openRecipeDetail(r.id, () => { refreshLikeMembers().then(renderStrip); loadFeed(false); })
        },
          el('div', { className: 'recipe-list-thumb' }, cover ? el('img', { src: cover, loading: 'lazy', alt: '' }) : '🍲'),
          el('div', { style: { flex: '1', minWidth: '0' } },
            el('div', { className: 'recipe-title' }, r.name),
            reason ? el('div', { className: 'reason-badge', style: { marginTop: '3px', display: 'inline-block' } }, reason) : null,
            ing ? el('div', { className: 'recipe-sub', style: { marginTop: '3px' } }, ing) : null,
            el('div', { className: 'recipe-meta' },
              r.cooking_time ? `⏱ ${r.cooking_time}m` : null,
              (r.like_count || 0) > 0 ? `♥ ${r.like_count}` : null,
              r.is_favorite ? '★' : null
            )
          )
        ));
      });
    } else {
      const grid = el('div', { className: 'recipe-grid' });
      feedState.rows.forEach(r => {
        const cover = mediaUrl(r.cover_image || r.coverImage);
        const reason = r.recommend_reason || r.recommendReason;
        const ing = r.ingredient_preview || r.ingredientPreview || '';
        grid.appendChild(el('article', {
          className: 'recipe-card',
          onClick: () => openRecipeDetail(r.id, () => { refreshLikeMembers().then(renderStrip); loadFeed(false); })
        },
          el('div', { className: 'recipe-cover' }, cover ? el('img', { src: cover, loading: 'lazy', alt: '' }) : '🍲'),
          el('div', { className: 'recipe-body' },
            el('div', { className: 'recipe-title' }, r.name),
            reason ? el('div', { className: 'reason-badge' }, reason) : null,
            ing ? el('div', { className: 'recipe-sub' }, ing) : null,
            el('div', { className: 'recipe-meta' },
              r.cooking_time ? el('span', {}, `⏱ ${r.cooking_time}m`) : null,
              (r.like_count || 0) > 0 ? el('span', {}, `♥ ${r.like_count}`) : null,
              r.is_favorite ? el('span', { style: { color: 'var(--amber)' } }, '★') : null
            )
          )
        ));
      });
      listHost.appendChild(grid);
    }

    if (feedState.rows.length < feedState.total) {
      moreWrap.appendChild(el('button', {
        className: 'btn sm',
        onClick: () => loadFeed(true)
      }, t('加载更多菜谱…', 'Load more…')));
    }
  }

  async function loadFeed(append = false) {
    if (feedState.loading) return;
    feedState.loading = true;
    const nextPage = append ? feedState.page + 1 : 1;
    if (!append) {
      listHost.replaceChildren(el('div', { className: 'empty-box' }, t('正在加载菜谱…', 'Loading recipes…')));
    }
    try {
      const q = new URLSearchParams({
        scope: 'discovery',
        origin: 'all',
        keyword: state.recipeQuery || '',
        sources: feedState.sources || '',
        scene: feedState.scene || '',
        seed: feedState.seed,
        page: String(nextPage),
        likedByUserIds: [...feedState.likedUserIds].join(','),
        likeMatchMode: feedState.likeMatchMode,
      });
      if (isLoggedIn() && state.kitchenId) q.set('kitchenId', String(state.kitchenId));
      const data = await api(`/api/recipes/browse?${q.toString()}`, { silent401: true });
      const items = data?.list || data?.items || data?.records || [];
      feedState.total = Number(data?.total ?? items.length);
      feedState.page = nextPage;
      feedState.rows = append ? [...feedState.rows, ...items] : items;
      renderCards();
    } catch (e) {
      listHost.replaceChildren(el('div', { className: 'empty-box' },
        el('p', {}, e.message),
        el('button', { className: 'btn sm', onClick: () => loadFeed(false) }, t('重试', 'Retry'))
      ));
    } finally {
      feedState.loading = false;
    }
  }

  await refreshLikeMembers();
  renderStrip();
  await loadFeed(false);
}

/* ==================== 菜谱详情 + 分步计时做菜模式 ==================== */
export async function openRecipeDetail(recipeId, onChanged) {
  openOverlay(t('菜谱详情', 'Recipe Detail'), async (body, close, head) => {
    body.replaceChildren(el('div', { className: 'empty-box' }, t('正在加载…', 'Loading…')));

    const reloadDetail = async () => {
      try {
        const r = await api(`/api/recipes/${recipeId}`, { silent401: true });
        recordBrowseHistory(r);
        renderDetail(r);
      } catch (e) {
        body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
      }
    };

    const renderDetail = async r => {
      body.replaceChildren();
      const canEdit = isLoggedIn() && Number(r.creator_id) === state.userId;
      // 更新顶栏右侧操作
      const oldMore = head.querySelector('.detail-actions');
      if (oldMore) oldMore.remove();
      const actionBox = el('div', { className: 'row-center detail-actions' });
      if (canEdit) {
        actionBox.appendChild(el('button', {
          className: 'btn sm tonal',
          onClick: () => openRecipeEditor({ recipeId: r.id, onSaved: () => { reloadDetail(); if (onChanged) onChanged(); } })
        }, t('编辑', 'Edit')));
      } else if (isLoggedIn()) {
        actionBox.appendChild(el('button', {
          className: 'btn sm tonal',
          onClick: () => openRecipeEditor({ adaptSourceId: r.id, onSaved: () => { if (onChanged) onChanged(); } })
        }, t('Copy改编', 'Copy & Edit')));
      }
      head.appendChild(actionBox);

      const cover = mediaUrl(r.cover_image);
      if (cover) {
        body.appendChild(el('div', {
          style: { margin: '0 12px 10px', borderRadius: '16px', overflow: 'hidden', maxHeight: '260px', border: '1px solid var(--outline)' },
          onClick: () => showFullPhoto(cover)
        }, el('img', { src: cover, style: { width: '100%', maxHeight: '260px', objectFit: 'cover', display: 'block' } })));
      }

      // 标题与核心互动卡
      const tags = (r.tags || []).map(tg => tg.display_value || tg.tag_value).filter(Boolean).slice(0, 6);
      const heroCard = el('div', { className: 'paper-card' },
        el('h1', { style: { fontSize: '21px', margin: '0 0 6px', lineHeight: '1.25' } }, r.name),
        r.source_recipe_name ? el('div', { className: 'muted', style: { fontSize: '12px', marginBottom: '6px' } },
          `${t('改编自：', 'Adapted from: ')}${r.source_recipe_name}`) : null,
        el('div', { className: 'row-center', style: { flexWrap: 'wrap', fontSize: '12.5px', color: 'var(--muted)', marginBottom: '8px' } },
          r.creator?.username ? el('span', {}, `👩‍🍳 ${r.creator.username}`) : null,
          r.cooking_time ? el('span', {}, `⏱ ${r.cooking_time} ${t('分钟', 'min')}`) : null,
          r.servings ? el('span', {}, `🍽 ${r.servings} ${t('人份', 'servings')}`) : null
        ),
        tags.length ? el('div', { style: { display: 'flex', flexWrap: 'wrap', gap: '5px', marginBottom: '10px' } },
          tags.map(tg => el('span', { className: 'reason-badge' }, tg))
        ) : null,
        r.description ? el('p', { style: { margin: '8px 0', whiteSpace: 'pre-wrap', fontSize: '14.5px', color: 'var(--ink)' } }, r.description) : null
      );

      // 互动按钮栏：爱吃 / 收藏 / 贴到冰箱菜单 / 分享
      const reactionRow = el('div', { style: { display: 'flex', flexWrap: 'wrap', gap: '6px', marginTop: '10px' } },
        el('button', {
          className: 'btn sm ' + (r.is_liked ? 'primary' : ''),
          onClick: async () => {
            if (!requireLoginOrGoProfile()) return;
            await api(`/api/recipes/${r.id}/like`, { method: 'POST' });
            if (onChanged) onChanged();
            reloadDetail();
          }
        }, `♥ ${t('爱吃', 'Like')} (${r.like_count || 0})`),
        el('button', {
          className: 'btn sm ' + (r.is_favorite ? 'tonal' : ''),
          onClick: async () => {
            if (!requireLoginOrGoProfile()) return;
            await api(`/api/recipes/${r.id}/favorite`, { method: 'POST' });
            if (onChanged) onChanged();
            reloadDetail();
          }
        }, `★ ${t('收藏', 'Star')} (${r.favorite_count || 0})`),
        el('button', {
          className: 'btn sm',
          onClick: () => {
            if (!requireLoginOrGoProfile()) return;
            openStickerComposer({
              prefillRecipe: { recipe_id: r.id, name: r.name },
              onSaved: () => toast(t('已贴上冰箱门！', 'Added to fridge door!'))
            });
          }
        }, t('📌 贴上点菜', '📌 Plan meal')),
        el('button', {
          className: 'btn sm',
          onClick: () => shareRecipeSheet(r, canEdit, () => { close(); if (onChanged) onChanged(); })
        }, t('分享 / 更多', 'Share / More'))
      );
      heroCard.appendChild(reactionRow);
      body.appendChild(heroCard);

      // 家庭成员谁爱吃这道菜 + 一键代家人标记
      if (isLoggedIn() && state.kitchenId) {
        const loversCard = el('div', { className: 'paper-card', style: { background: 'var(--pale)' } });
        body.appendChild(loversCard);
        api(`/api/recipes/${r.id}/like-members?kitchenId=${state.kitchenId}`, { silent401: true }).then(members => {
          if (!Array.isArray(members) || !members.length) { loversCard.remove(); return; }
          const likedNames = members.filter(m => m.liked).map(memberDisplayName);
          loversCard.replaceChildren(
            el('div', { className: 'row-between' },
              el('span', { style: { fontSize: '13.5px', fontWeight: '700', color: 'var(--primary-dark)' } },
                likedNames.length
                  ? t(`❤️ 爱吃这道菜：${likedNames.join('、')}`, `❤️ Loved by: ${likedNames.join(', ')}`)
                  : t('❤️ 标记家里谁爱吃这道菜', '❤️ Mark which family members love this dish')
              ),
              el('button', {
                className: 'btn sm',
                onClick: () => openMarkFamilyLoversSheet(r.id, members, () => { reloadDetail(); if (onChanged) onChanged(); })
              }, t('标记家人', 'Edit'))
            )
          );
        }).catch(() => loversCard.remove());
      }

      // 食材清单
      const ings = r.ingredients || [];
      if (ings.length) {
        body.appendChild(el('div', { className: 'paper-card' },
          el('strong', { style: { display: 'block', fontSize: '16px', marginBottom: '8px' } }, t('🥕 食材用料', '🥕 Ingredients')),
          ...ings.map(ri => el('div', {
            className: 'row-between',
            style: { padding: '6px 0', borderBottom: '1px dashed var(--outline-soft)', fontSize: '14.5px' }
          },
            el('span', {}, ri.ingredient?.name || ''),
            el('span', { className: 'muted' }, ri.amount || '')
          ))
        ));
      }

      // 做法步骤 + 开始做菜分步倒计时
      const steps = r.steps || [];
      if (steps.length) {
        const stepCard = el('div', { className: 'paper-card' },
          el('div', { className: 'row-between', style: { marginBottom: '10px' } },
            el('strong', { style: { fontSize: '16px' } }, t('🍳 做法步骤', '🍳 Cooking Steps')),
            el('button', { className: 'btn sm primary', onClick: () => openCookingTimerMode(r.name, steps) },
              t('▶ 开始做菜计时', '▶ Start Cooking Mode'))
          )
        );
        steps.forEach((st, i) => {
          const stImg = mediaUrl(st.image);
          stepCard.appendChild(el('div', { style: { marginBottom: '12px' } },
            el('div', { style: { fontWeight: '750', color: 'var(--primary-dark)', fontSize: '13.5px', marginBottom: '3px' } },
              `${t(`步骤 ${i + 1}`, `Step ${i + 1}`)}${st.duration ? ` · ⏱ ${st.duration}${t('分钟', 'm')}` : ''}`
            ),
            el('div', { style: { fontSize: '15px', whiteSpace: 'pre-wrap', lineHeight: '1.55' } }, st.description),
            stImg ? el('img', {
              src: stImg,
              style: { width: '100%', maxHeight: '200px', objectFit: 'cover', borderRadius: '12px', marginTop: '6px' },
              onClick: () => showFullPhoto(stImg)
            }) : null
          ));
        });
        body.appendChild(stepCard);
      }

      // 外部教程链接 & 私密馆子链接
      const extLinks = r.external_recipes || [];
      if (extLinks.length) {
        body.appendChild(el('div', { className: 'paper-card' },
          el('strong', { style: { display: 'block', fontSize: '15.5px', marginBottom: '8px' } }, t('🔗 参考教程外链', '🔗 Tutorial Links')),
          ...extLinks.map(lk => el('a', {
            href: lk.url, target: '_blank', rel: 'noopener noreferrer',
            style: { display: 'block', padding: '7px 0', color: 'var(--primary-dark)', textDecoration: 'none', borderBottom: '1px solid var(--outline-soft)' }
          }, `↗ ${lk.title || lk.url}`, lk.notes ? el('div', { className: 'muted', style: { fontSize: '12px' } }, lk.notes) : null))
        ));
      }

      const restLinks = r.restaurant_links || [];
      if (restLinks.length) {
        body.appendChild(el('div', { className: 'paper-card' },
          el('strong', { style: { display: 'block', fontSize: '15.5px', marginBottom: '4px' } }, t('🏪 店铺 / 饭店 / 外卖链接（公开广场隐藏，主动分享可见）', '🏪 Shop & Restaurant Links (hidden in public catalog, shown on share)')),
          ...restLinks.map(lk => el('a', {
            href: lk.url, target: '_blank', rel: 'noopener noreferrer',
            style: { display: 'block', padding: '7px 0', color: 'var(--primary-dark)', textDecoration: 'none', borderBottom: '1px solid var(--outline-soft)' }
          }, `🍽 ${lk.title || lk.url}`, lk.notes ? el('div', { className: 'muted', style: { fontSize: '12px' } }, lk.notes) : null))
        ));
      }
    };

    await reloadDetail();
  });
}

function openMarkFamilyLoversSheet(recipeId, members, onDone) {
  const others = members.filter(m => m.id !== state.userId);
  if (!others.length) {
    toast(t('当前厨房暂无其他家庭群成员；你自己的喜好可直接点「♥ 爱吃」', 'No other group members in this kitchen yet'));
    return;
  }
  const checked = new Set(others.filter(m => m.liked).map(m => m.id));
  openSheet((panel, close) => {
    const list = el('div', { style: { display: 'flex', flexDirection: 'column', gap: '6px', margin: '12px 0' } });
    const draw = () => {
      list.replaceChildren(...others.map(m => {
        const on = checked.has(m.id);
        return el('div', {
          className: 'paper-card',
          style: {
            margin: '0', display: 'flex', justifyContent: 'space-between',
            background: on ? 'var(--pale)' : 'var(--surface)', borderColor: on ? 'var(--primary)' : 'var(--outline)'
          },
          onClick: () => { if (on) checked.delete(m.id); else checked.add(m.id); draw(); }
        }, el('strong', {}, memberDisplayName(m)), el('span', {}, on ? '❤️' : '🤍'));
      }));
    };
    draw();
    panel.append(
      el('strong', { style: { fontSize: '18px' } }, t('标记爱吃这道菜的家人', 'Mark Family Members Who Love This')),
      list,
      el('button', {
        className: 'btn primary', style: { width: '100%' },
        onClick: async () => {
          try {
            for (const m of others) {
              const nowLiked = checked.has(m.id);
              if (Boolean(m.liked) !== nowLiked) {
                await api(`/api/recipes/${recipeId}/like-for`, { method: 'POST', body: { user_id: m.id, liked: nowLiked } });
              }
            }
            toast(t('已保存家人喜好', 'Saved family likes'));
            close();
            if (onDone) onDone();
          } catch (e) { toast(e); }
        }
      }, t('保存', 'Save'))
    );
  });
}

function shareRecipeSheet(recipe, canDelete, onDeleted) {
  openSheet((panel, close) => {
    const box = el('div', { style: { display: 'flex', flexDirection: 'column', gap: '8px' } },
      el('strong', { style: { fontSize: '17px', marginBottom: '4px' } }, recipe.name),
      el('button', {
        className: 'btn',
        onClick: async () => {
          try {
            const res = await api(`/api/recipes/${recipe.id}/public-share`, { method: 'POST' });
            const url = location.origin + (res.path || '');
            if (navigator.share) {
              await navigator.share({ title: recipe.name, url });
            } else {
              await navigator.clipboard.writeText(`${recipe.name} ${url}`);
              toast(t('免登录菜谱分享链接已复制！', 'Public recipe link copied!'));
            }
            close();
          } catch (e) { toast(e); }
        }
      }, t('🔗 复制/发送免登录网页分享链接', '🔗 Share public web link'))
    );
    if (isLoggedIn()) {
      box.appendChild(el('button', {
        className: 'btn',
        onClick: async () => {
          try {
            const groups = (await api('/api/groups/list')) || [];
            close();
            if (!groups.length) { toast(t('暂无家庭群组', 'No family groups yet')); return; }
            openSheet((p2, c2) => {
              p2.append(
                el('strong', { style: { display: 'block', marginBottom: '10px' } }, t('发送到家庭群聊', 'Send to Family Group')),
                ...groups.map(g => el('button', {
                  className: 'btn', style: { width: '100%', marginBottom: '6px' },
                  onClick: async () => {
                    await api(`/api/recipes/${recipe.id}/share-chat`, {
                      method: 'POST',
                      body: { group_id: g.id, client_message_id: crypto.randomUUID() }
                    });
                    toast(t('已发送到群聊', 'Sent to group chat'));
                    c2();
                  }
                }, g.name))
              );
            });
          } catch (e) { toast(e); }
        }
      }, t('💬 发送卡片到家庭群聊', '💬 Send card to family group')));
    }
    if (canDelete || recipe.can_delete) {
      box.appendChild(el('button', {
        className: 'btn danger',
        onClick: async () => {
          if (!confirm(t(`确定删除菜谱「${recipe.name}」吗？（可在回收站恢复）`, `Delete "${recipe.name}"?`))) return;
          try {
            await api(`/api/recipes/${recipe.id}`, { method: 'DELETE' });
            toast(t('已移入回收站', 'Moved to trash'));
            close();
            if (onDeleted) onDeleted();
          } catch (e) { toast(e); }
        }
      }, t('🗑 删除这道菜谱', '🗑 Delete recipe')));
    }
    panel.appendChild(box);
  });
}

function openCookingTimerMode(recipeName, steps) {
  let idx = 0;
  let timerSec = 0;
  let intervalId = null;

  openOverlay(`🍳 ${recipeName}`, (body, close) => {
    const draw = () => {
      if (intervalId) { clearInterval(intervalId); intervalId = null; }
      const st = steps[idx];
      timerSec = (st.duration || 0) * 60;
      const timerDisplay = el('div', { style: { fontSize: '34px', fontWeight: '800', color: 'var(--primary)', textAlign: 'center', margin: '12px 0' } });
      const fmt = s => `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
      if (st.duration) timerDisplay.textContent = fmt(timerSec);

      const startBtn = st.duration ? el('button', {
        className: 'btn tonal',
        onClick: () => {
          if (intervalId) {
            clearInterval(intervalId); intervalId = null;
            startBtn.textContent = t('继续计时', 'Resume');
            return;
          }
          startBtn.textContent = t('暂停计时', 'Pause');
          intervalId = setInterval(() => {
            if (timerSec > 0) {
              timerSec--;
              timerDisplay.textContent = fmt(timerSec);
            } else {
              clearInterval(intervalId); intervalId = null;
              toast(t(`⏰ 步骤 ${idx + 1} 计时完成！`, `⏰ Step ${idx + 1} timer finished!`), 4500);
            }
          }, 1000);
        }
      }, t('⏱ 开始本步倒计时', '⏱ Start step timer')) : null;

      body.replaceChildren(
        el('div', { className: 'paper-card', style: { padding: '20px 18px' } },
          el('div', { className: 'muted', style: { fontWeight: '700', marginBottom: '8px' } },
            t(`第 ${idx + 1} / ${steps.length} 步`, `Step ${idx + 1} of ${steps.length}`)),
          el('div', { style: { fontSize: '19px', lineHeight: '1.6', whiteSpace: 'pre-wrap', marginBottom: '14px' } }, st.description),
          st.image ? el('img', { src: mediaUrl(st.image), style: { width: '100%', borderRadius: '14px', maxHeight: '220px', objectFit: 'cover' } }) : null,
          st.duration ? timerDisplay : null,
          startBtn ? el('div', { style: { textAlign: 'center' } }, startBtn) : null
        ),
        el('div', { className: 'row-center', style: { padding: '8px 14px' } },
          el('button', { className: 'btn', style: { flex: '1' }, disabled: idx === 0, onClick: () => { idx--; draw(); } }, t('上一步', 'Previous')),
          idx < steps.length - 1
            ? el('button', { className: 'btn primary', style: { flex: '1.3' }, onClick: () => { idx++; draw(); } }, t('下一步 ›', 'Next ›'))
            : el('button', { className: 'btn primary', style: { flex: '1.3' }, onClick: () => { if (intervalId) clearInterval(intervalId); toast(t('🎉 辛苦啦，开饭！', '🎉 Enjoy your meal!')); close(); } }, t('✓ 完成做菜', '✓ Finish'))
        )
      );
    };
    draw();
  });
}

/* ==================== 新建/编辑菜谱（含 AI 整理 + 菜名实时去重 Copy 改编） ==================== */
export function openRecipeEditor({ recipeId = null, adaptSourceId = null, openAi = false, onSaved = null } = {}) {
  if (!requireLoginOrGoProfile()) return;

  let curRecipeId = recipeId;
  let curAdaptId = adaptSourceId;
  let coverUrl = '';
  let visibility = 'group';
  let targetKitchenId = state.kitchenId;
  let targetGroupId = state.groupId;
  let dismissedSim = '';
  let simTimer = null;

  openOverlay(curRecipeId ? t('编辑菜谱', 'Edit Recipe') : t('新建菜谱', 'New Recipe'), async (body, close, head) => {
    const nameInp = el('input', { className: 'field-input', placeholder: t('菜名（必填，如：外婆红烧肉）', 'Dish name (required)') });
    const adaptBanner = el('div', { className: 'paper-card', style: { background: 'var(--pale)', color: 'var(--primary-dark)', fontSize: '12.5px', fontWeight: '700' }, hidden: true });
    const simBox = el('div', { className: 'paper-card', style: { borderColor: 'var(--primary)' }, hidden: true });
    const coverBox = el('div', { style: { marginTop: '6px' } });
    const descInp = el('textarea', { className: 'field-textarea', placeholder: t('心得、火候秘诀或口味备注（选填）', 'Tips or notes (optional)') });
    const ingInp = el('textarea', { className: 'field-textarea', placeholder: t('每行一项，格式：食材名 | 用量\n例如：\n五花肉 | 500g\n冰糖 | 15g', 'One per line: Ingredient | Amount') });
    const stepInp = el('textarea', { className: 'field-textarea', style: { minHeight: '120px' }, placeholder: t('每行一步做法（无需写序号）', 'One step per line') });
    const timeInp = el('input', { className: 'field-input', type: 'number', placeholder: t('总耗时（分钟，选填）', 'Minutes (optional)') });
    const tagsInp = el('input', { className: 'field-input', placeholder: t('标签，空格分隔，如：家常菜 快手 下饭', 'Tags separated by space') });
    const extInp = el('textarea', { className: 'field-textarea', style: { minHeight: '64px' }, placeholder: t('参考教程网址，每行一个 https://...（选填）', 'Tutorial URLs, one per line') });
    const restInp = el('textarea', { className: 'field-textarea', style: { minHeight: '64px' }, placeholder: t('私藏饭店/外卖链接，每行一个（仅好友与家人可见）', 'Private restaurant URLs, one per line') });
    const visSelect = el('select', { className: 'field-input' },
      el('option', { value: 'group' }, t(`当前厨房可见（${state.kitchenName || '默认厨房'}）`, `Current kitchen (${state.kitchenName || 'Kitchen'})`)),
      el('option', { value: 'public' }, t('公开可见（需上传图片）', 'Public (requires photo)')),
      el('option', { value: 'private' }, t('仅自己可见', 'Only me'))
    );

    const renderCover = () => {
      coverBox.replaceChildren(
        coverUrl ? el('div', { style: { position: 'relative', marginBottom: '8px' } },
          el('img', { src: mediaUrl(coverUrl), style: { width: '100%', maxHeight: '190px', objectFit: 'cover', borderRadius: '12px' } }),
          el('button', { className: 'btn sm danger', style: { marginTop: '4px' }, onClick: () => { coverUrl = ''; renderCover(); } }, t('移除封面图', 'Remove photo'))
        ) : null,
        el('div', { className: 'row-center' },
          el('button', {
            className: 'btn sm',
            onClick: async () => {
              const f = await pickImageFile({ camera: true });
              if (!f) return;
              try { toast(t('正在上传照片…', 'Uploading photo…')); coverUrl = await uploadPhotoFile(f, 'cover'); renderCover(); } catch (e) { toast(e); }
            }
          }, t('📷 拍照上传', '📷 Take photo')),
          el('button', {
            className: 'btn sm',
            onClick: async () => {
              const f = await pickImageFile({ camera: false });
              if (!f) return;
              try { toast(t('正在上传照片…', 'Uploading photo…')); coverUrl = await uploadPhotoFile(f, 'cover'); renderCover(); } catch (e) { toast(e); }
            }
          }, t('🖼 从相册选图', '🖼 From library'))
        )
      );
    };
    renderCover();

    const loadFromSource = async (id, isAdapt, keepCustomTitle = '') => {
      try {
        const src = await api(`/api/recipes/${id}`);
        nameInp.value = keepCustomTitle || src.name || '';
        descInp.value = src.description || '';
        coverUrl = src.cover_image || '';
        renderCover();
        timeInp.value = src.cooking_time || '';
        ingInp.value = (src.ingredients || []).map(x => `${x.ingredient?.name || ''}${x.amount ? ' | ' + x.amount : ''}`).join('\n');
        stepInp.value = (src.steps || []).map(x => x.description || '').join('\n');
        tagsInp.value = (src.tags || []).map(x => x.tag_value).filter(Boolean).join(' ');
        extInp.value = (src.external_recipes || []).map(x => x.url).filter(Boolean).join('\n');
        if (!isAdapt || Number(src.creator_id) === state.userId) {
          restInp.value = (src.restaurant_links || []).map(x => x.url).filter(Boolean).join('\n');
        }
        if (isAdapt) {
          visibility = 'group';
          visSelect.value = 'group';
          targetKitchenId = state.kitchenId;
          targetGroupId = state.groupId;
          adaptBanner.textContent = t(`📋 正在基于「${src.name}」Copy 改编，保存后将存入当前厨房`, `📋 Copy-editing from "${src.name}"`);
          adaptBanner.hidden = false;
          simBox.hidden = true;
        } else {
          visibility = src.visibility || 'group';
          visSelect.value = visibility;
          targetKitchenId = src.kitchen_id || state.kitchenId;
          targetGroupId = src.owner_group_id || state.groupId;
        }
      } catch (e) { toast(e); }
    };

    // 实时菜名去重辅助
    nameInp.addEventListener('input', () => {
      clearTimeout(simTimer);
      if (curRecipeId || curAdaptId) { simBox.hidden = true; return; }
      const q = nameInp.value.trim();
      if (q.length < 2 || q === dismissedSim) { simBox.hidden = true; return; }
      simTimer = setTimeout(async () => {
        try {
          const items = await api(`/api/recipes/similar?name=${encodeURIComponent(q)}`);
          if (!Array.isArray(items) || !items.length || nameInp.value.trim() !== q) {
            simBox.hidden = true;
            return;
          }
          simBox.replaceChildren(
            el('div', { className: 'row-between', style: { marginBottom: '6px' } },
              el('strong', { style: { fontSize: '12.5px', color: 'var(--primary-dark)' } }, t('💡 发现已有相似菜谱（避免重复录入）', '💡 Similar recipes found')),
              el('button', { className: 'btn sm', style: { minHeight: '26px', padding: '2px 8px' }, onClick: () => { dismissedSim = q; simBox.hidden = true; } }, t('继续新建 ✕', 'Dismiss ✕'))
            ),
            ...items.map(it => {
              const badge = it.relation === 'mine'
                ? t('我已创建', 'Mine')
                : it.relation === 'family' ? `${t('家人', 'Family')}${it.creator_name ? ':' + it.creator_name : ''}` : t('公开菜谱', 'Public');
              return el('div', { className: 'row-between', style: { padding: '6px 0', borderTop: '1px solid var(--outline-soft)' } },
                el('div', { style: { minWidth: '0', flex: '1' } },
                  el('div', { style: { fontSize: '13.5px', fontWeight: '700', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' } }, `[${badge}] ${it.name}`),
                  it.ingredient_preview ? el('div', { className: 'muted', style: { fontSize: '11.5px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' } }, it.ingredient_preview) : null
                ),
                el('div', { className: 'row-center' },
                  el('button', {
                    className: 'btn sm',
                    onClick: () => { close(); openRecipeDetail(it.id, onSaved); }
                  }, t('采纳', 'Use')),
                  el('button', {
                    className: 'btn sm tonal',
                    onClick: () => {
                      simBox.hidden = true;
                      if (it.relation === 'mine') {
                        curRecipeId = it.id;
                        curAdaptId = null;
                        loadFromSource(it.id, false);
                        toast(t(`已切换为修改「${it.name}」`, `Editing "${it.name}"`));
                      } else {
                        const custom = q.length > it.name.length && q.includes(it.name) ? q : '';
                        curAdaptId = it.id;
                        loadFromSource(it.id, true, custom);
                        toast(t(`已载入「${it.name}」为底稿`, `Copied "${it.name}" as draft`));
                      }
                    }
                  }, it.relation === 'mine' ? t('去修改', 'Edit') : t('Copy编辑', 'Copy'))
                )
              );
            })
          );
          simBox.hidden = false;
        } catch {}
      }, 360);
    });

    const openAiSheet = () => {
      openSheet((panel, closeAi) => {
        const rawArea = el('textarea', {
          className: 'field-textarea',
          style: { minHeight: '150px' },
          placeholder: t('粘贴任意菜谱文案、小红书/下厨房笔记、聊天记录或外卖探店链接，AI 自动提取食材、步骤、耗时与外链…', 'Paste any recipe text, chat message, or video caption…')
        });
        const parseBtn = el('button', {
          className: 'btn primary', style: { width: '100%', marginTop: '10px' },
          onClick: async () => {
            const txt = rawArea.value.trim();
            if (!txt) return;
            parseBtn.disabled = true;
            parseBtn.textContent = t('✨ AI 正在智能整理…', '✨ Parsing with AI…');
            try {
              const draft = await api('/api/recipes/ai-parse', { method: 'POST', body: { text: txt } });
              if (draft.name) { nameInp.value = draft.name; nameInp.dispatchEvent(new Event('input')); }
              if (draft.notes) descInp.value = draft.notes;
              if (draft.cooking_time) timeInp.value = draft.cooking_time;
              if (Array.isArray(draft.ingredients) && draft.ingredients.length) {
                ingInp.value = draft.ingredients.map(i => `${i.name}${i.amount ? ' | ' + i.amount : ''}`).join('\n');
              }
              if (Array.isArray(draft.steps) && draft.steps.length) {
                stepInp.value = draft.steps.map(s => s.description).join('\n');
              }
              if (draft.tags) {
                const flat = Object.values(draft.tags).flat().filter(Boolean);
                if (flat.length) tagsInp.value = flat.join(' ');
              }
              if (Array.isArray(draft.external_recipes) && draft.external_recipes.length) {
                extInp.value = draft.external_recipes.map(l => l.url).filter(Boolean).join('\n');
              }
              if (Array.isArray(draft.restaurant_links) && draft.restaurant_links.length) {
                restInp.value = draft.restaurant_links.map(l => l.url).filter(Boolean).join('\n');
              }
              toast(t('✨ AI 整理完成，请核对后保存', '✨ AI draft ready — review and save'));
              closeAi();
            } catch (e) {
              toast(e);
              parseBtn.disabled = false;
              parseBtn.textContent = t('开始智能整理', 'Parse Recipe');
            }
          }
        }, t('开始智能整理', 'Parse Recipe'));
        panel.append(
          el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '8px' } }, t('✨ AI 菜谱文字整理', '✨ AI Recipe Parser')),
          rawArea,
          parseBtn
        );
      });
    };

    const saveBtn = el('button', {
      className: 'btn primary sm',
      onClick: async () => {
        const title = nameInp.value.trim();
        if (!title) { toast(t('请填写菜名', 'Please enter dish name')); nameInp.focus(); return; }
        visibility = visSelect.value;
        if (visibility === 'public' && !coverUrl) {
          toast(t('公开菜谱需要上传封面图；已自动为你切为「当前厨房可见」', 'Public recipes need a photo; switched to Current Kitchen'));
          visibility = 'group';
          visSelect.value = 'group';
        }
        saveBtn.disabled = true;
        try {
          // 解析食材为后端标准 Ingredient ID
          const ingLines = ingInp.value.split('\n').map(l => l.trim()).filter(Boolean);
          const ingredients = [];
          for (let i = 0; i < ingLines.length; i++) {
            const [rawNm, rawAmt] = ingLines[i].split('|').map(s => (s || '').trim());
            if (!rawNm) continue;
            const createdIng = await api('/api/fridge/ingredients', { method: 'POST', body: { name: rawNm } });
            if (createdIng?.id) {
              ingredients.push({ ingredient_id: createdIng.id, amount: rawAmt || '', is_main: i < 2 });
            }
          }
          const steps = stepInp.value.split('\n').map(s => s.trim()).filter(Boolean).map((desc, idx) => ({
            step_number: idx + 1,
            description: desc,
          }));
          const tags = tagsInp.value.split(/[\s,，、#]+/).map(s => s.trim()).filter(Boolean).map(v => ({
            tag_type: 'custom',
            tag_value: v,
          }));
          const parseUrls = raw => raw.split('\n').map(s => s.trim()).filter(u => /^https?:\/\//i.test(u)).map((u, idx) => ({
            title: title,
            url: u,
            sort_order: idx,
          }));

          const payload = {
            recipe: {
              id: curRecipeId || undefined,
              name: title,
              description: descInp.value.trim(),
              cover_image: coverUrl || null,
              cooking_time: timeInp.value ? Number(timeInp.value) : null,
              visibility,
              kitchen_id: targetKitchenId || state.kitchenId,
              owner_group_id: targetGroupId || state.groupId,
              source_recipe_id: curRecipeId ? undefined : (curAdaptId || undefined),
            },
            ingredients,
            steps,
            tags,
            external_recipes: parseUrls(extInp.value),
            restaurant_links: parseUrls(restInp.value),
          };

          if (curRecipeId) {
            await api(`/api/recipes/${curRecipeId}`, { method: 'PUT', body: payload });
            toast(t('菜谱已更新', 'Recipe updated'));
          } else {
            await api('/api/recipes', { method: 'POST', body: payload });
            toast(t('菜谱已保存', 'Recipe created'));
          }
          close();
          if (onSaved) onSaved();
        } catch (e) {
          toast(e);
        } finally {
          saveBtn.disabled = false;
        }
      }
    }, t('保存', 'Save'));
    head.appendChild(saveBtn);

    body.append(
      el('div', { style: { padding: '0 12px 10px' } },
        el('button', { className: 'btn tonal', style: { width: '100%' }, onClick: openAiSheet },
          t('✨ 粘贴文字一键 AI 智能整理菜谱', '✨ Paste text to AI-parse recipe'))
      ),
      adaptBanner,
      simBox,
      el('div', { className: 'paper-card' },
        el('label', { className: 'field-label', style: { marginTop: '0' } }, t('菜名 *', 'Dish Name *')),
        nameInp,
        el('label', { className: 'field-label' }, t('封面照片', 'Cover Photo')),
        coverBox,
        el('label', { className: 'field-label' }, t('可见范围', 'Visibility')),
        visSelect,
        el('label', { className: 'field-label' }, t('食材与用量', 'Ingredients')),
        ingInp,
        el('label', { className: 'field-label' }, t('做法步骤', 'Steps')),
        stepInp,
        el('label', { className: 'field-label' }, t('心得与备注', 'Notes & Tips')),
        descInp,
        el('label', { className: 'field-label' }, t('总耗时（分钟）', 'Cooking Time (min)')),
        timeInp,
        el('label', { className: 'field-label' }, t('标签', 'Tags')),
        tagsInp,
        el('label', { className: 'field-label' }, t('参考教程外链', 'Tutorial Links')),
        extInp,
        el('label', { className: 'field-label' }, t('私藏饭店/外卖外链（仅好友与家人可见）', 'Private Restaurant Links')),
        restInp
      )
    );

    if (curRecipeId) await loadFromSource(curRecipeId, false);
    else if (curAdaptId) await loadFromSource(curAdaptId, true);
    if (openAi) setTimeout(openAiSheet, 100);
  });
}
