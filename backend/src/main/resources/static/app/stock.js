import {
  state, t, api, el, toast, mediaUrl, isLoggedIn,
  openSheet, openOverlay, showFullPhoto, pickImageFile, uploadPhotoFile, compressImage
} from './api.js';
import { searchRecipesByKeyword } from './recipes.js';

const stockState = {
  categoryFilter: '',
  statusFilter: '', // '' | expiring | expired
  items: [],
  staples: [],
};

const STORAGE_ZONES = ['冷藏', '冷冻', '常温'];

function storageDisplay(val) {
  if (state.lang !== 'en') return val || '冷藏';
  if (val === '冷冻') return 'Freezer';
  if (val === '常温') return 'Pantry';
  return 'Chill';
}

function sceneBackgroundUrl() {
  if (state.stockMode === 'staples') return '/app/assets/bg_scene_pantry.webp';
  if (state.stockStorageFilter === '冷冻') return '/app/assets/bg_scene_freeze.webp';
  if (state.stockStorageFilter === '常温') return '/app/assets/bg_scene_pantry.webp';
  return '/app/assets/bg_scene_chill.webp';
}

export async function renderStockTab(container) {
  container.classList.add('no-scroll');
  container.replaceChildren();

  const topBar = el('div', { className: 'stock-top-bar' });
  const outer = el('div', { className: 'stock-compartment-outer' });
  const bg = el('div', { className: 'stock-scene-bg' });
  const veil = el('div', { className: 'stock-scene-veil' });
  const listScroll = el('div', { className: 'stock-list-scroll' });
  outer.append(bg, veil, listScroll);
  container.append(topBar, outer);

  function updateSceneBg() {
    bg.style.backgroundImage = `url('${sceneBackgroundUrl()}')`;
  }

  function renderTopBar() {
    updateSceneBg();
    const left = el('div', { className: 'filters-left' });
    if (state.stockMode === 'stock') {
      // 存储温区胶囊
      const stLabel = state.stockStorageFilter ? storageDisplay(state.stockStorageFilter) : t('存储', 'Storage');
      left.appendChild(el('button', {
        className: 'capsule' + (state.stockStorageFilter ? ' active' : ''),
        onClick: () => openSheet((p, close) => {
          p.append(
            el('strong', { style: { display: 'block', marginBottom: '10px', fontSize: '17px' } }, t('选择存储位置', 'Storage Location')),
            ...[
              ['', t('全部位置', 'All locations')],
              ['冷藏', `🧊 ${storageDisplay('冷藏')}`],
              ['冷冻', `❄️ ${storageDisplay('冷冻')}`],
              ['常温', `🧺 ${storageDisplay('常温')}`],
            ].map(([val, lbl]) => el('button', {
              className: 'btn', style: { width: '100%', marginBottom: '6px' },
              onClick: () => { state.stockStorageFilter = val; close(); renderTopBar(); renderItems(); }
            }, lbl))
          );
        })
      }, `${stLabel} ▾`));

      // 状态胶囊
      const statusNames = { '': t('状态', 'Status'), expiring: t('临期', 'Expiring'), expired: t('已过期', 'Expired') };
      left.appendChild(el('button', {
        className: 'capsule' + (stockState.statusFilter ? ' active' : ''),
        onClick: () => openSheet((p, close) => {
          p.append(
            el('strong', { style: { display: 'block', marginBottom: '10px', fontSize: '17px' } }, t('按保质期状态筛选', 'Filter by Status')),
            ...[['', t('全部状态', 'All')], ['expiring', t('⏰ 即将到期', '⏰ Expiring soon')], ['expired', t('⚠️ 已过期', '⚠️ Expired')]].map(([v, l]) =>
              el('button', {
                className: 'btn', style: { width: '100%', marginBottom: '6px' },
                onClick: () => { stockState.statusFilter = v; close(); renderTopBar(); renderItems(); }
              }, l)
            )
          );
        })
      }, `${statusNames[stockState.statusFilter]} ▾`));

      left.appendChild(el('button', {
        className: 'capsule',
        onClick: () => openAddStockSheet(null, () => loadData())
      }, t('＋ 记食材', '＋ Add')));
    } else {
      left.appendChild(el('button', {
        className: 'capsule solid',
        onClick: () => openStapleEditor(null, () => loadData())
      }, t('＋ 新增常备好物', '＋ New Staple')));
    }

    const modeSwitch = el('div', { className: 'seg-switch' },
      el('button', {
        className: state.stockMode === 'stock' ? 'active' : '',
        onClick: () => { if (state.stockMode !== 'stock') { state.stockMode = 'stock'; renderTopBar(); loadData(); } }
      }, t('库存', 'Stock')),
      el('button', {
        className: state.stockMode === 'staples' ? 'active' : '',
        onClick: () => { if (state.stockMode !== 'staples') { state.stockMode = 'staples'; renderTopBar(); loadData(); } }
      }, t('★ 常备', '★ Staples'))
    );
    topBar.replaceChildren(left, modeSwitch);
  }

  function renderItems() {
    listScroll.replaceChildren();
    const q = (state.stockQuery || '').trim().toLowerCase();

    if (state.stockMode === 'staples') {
      const filtered = stockState.staples.filter(s =>
        !q || (s.name || '').toLowerCase().includes(q) || (s.brand || '').toLowerCase().includes(q) || (s.notes || '').toLowerCase().includes(q)
      );
      if (!filtered.length) {
        listScroll.appendChild(el('div', {
          className: 'stock-item-card', style: { justifyContent: 'center', flexDirection: 'column', padding: '26px 16px', textAlign: 'center' }
        },
          el('div', { style: { fontWeight: '700', marginBottom: '6px' } }, t('还没有记录厨房常备好物', 'No kitchen staples saved yet')),
          el('div', { className: 'muted', style: { fontSize: '12.5px', marginBottom: '10px' } }, t('保存家里认准的酱油、米面粮油与包装图，下次买菜不买错同款', 'Save your preferred brands & package photos for easy restocking')),
          el('button', { className: 'btn sm primary', onClick: () => openStapleEditor(null, () => loadData()) }, t('＋ 新增常用品', '＋ Add Staple'))
        ));
        return;
      }
      filtered.forEach(s => {
        const thumb = mediaUrl((s.images || [])[0]);
        listScroll.appendChild(el('div', {
          className: 'stock-item-card',
          style: { cursor: 'pointer' },
          onClick: () => openStapleDetail(s.id, () => loadData())
        },
          el('div', {
            style: { width: '54px', height: '54px', borderRadius: '10px', background: 'var(--pale)', overflow: 'hidden', flexShrink: '0', display: 'grid', placeItems: 'center' }
          }, thumb ? el('img', { src: thumb, style: { width: '100%', height: '100%', objectFit: 'cover' } }) : '★'),
          el('div', { style: { flex: '1', minWidth: '0' } },
            el('div', { style: { fontWeight: '750', fontSize: '15px' } }, s.name),
            s.brand ? el('div', { style: { fontSize: '12px', color: 'var(--primary-dark)' } }, `${t('品牌：', 'Brand: ')}${s.brand}`) : null,
            s.notes ? el('div', { className: 'muted', style: { fontSize: '11.5px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' } }, `${t('备注：', 'Note: ')}${s.notes}`) : null
          ),
          el('button', {
            className: 'btn sm tonal',
            onClick: e => {
              e.stopPropagation();
              openAddStockSheet({ name: s.name, ingredient_id: s.ingredient_id, staple_id: s.id }, () => {
                state.stockMode = 'stock';
                renderTopBar();
                loadData();
              });
            }
          }, t('补入库存', 'Restock'))
        ));
      });
      return;
    }

    const filtered = stockState.items.filter(item => {
      const nm = item.ingredient?.name || item.ingredient_name || '';
      if (q && !nm.toLowerCase().includes(q) && !(item.notes || '').toLowerCase().includes(q)) return false;
      if (state.stockStorageFilter && (item.storage_location || '冷藏') !== state.stockStorageFilter) return false;
      if (stockState.statusFilter && item.status !== stockState.statusFilter) return false;
      return true;
    });

    if (!filtered.length) {
      listScroll.appendChild(el('div', {
        className: 'stock-item-card', style: { justifyContent: 'center', flexDirection: 'column', padding: '26px 16px', textAlign: 'center' }
      },
        el('div', { style: { fontWeight: '700', marginBottom: '6px' } }, t('这层冰箱空空如也', 'No items in this compartment')),
        el('div', { className: 'row-center', style: { marginTop: '6px' } },
          el('button', { className: 'btn sm primary', onClick: () => openReceiptCameraFlow(() => loadData()) }, t('📷 拍小票入库', '📷 Scan Receipt')),
          el('button', { className: 'btn sm', onClick: () => openAddStockSheet(null, () => loadData()) }, t('＋ 手动记食材', '＋ Add Item'))
        )
      ));
      return;
    }

    filtered.forEach(item => {
      const nm = item.ingredient?.name || item.ingredient_name || t('食材', 'Item');
      const statusBadge = item.status === 'expired'
        ? el('span', { className: 'reason-badge', style: { background: 'var(--danger-soft)', color: 'var(--danger)' } }, t('已过期', 'Expired'))
        : item.status === 'expiring'
          ? el('span', { className: 'reason-badge', style: { background: 'var(--amber-soft)', color: 'var(--amber)' } }, t('临期', 'Expiring'))
          : null;

      listScroll.appendChild(el('div', {
        className: 'stock-item-card',
        onClick: () => openStockItemActionSheet(item, nm, () => loadData())
      },
        el('div', { style: { flex: '1', minWidth: '0', cursor: 'pointer' } },
          el('div', { className: 'row-center' },
            el('strong', { style: { fontSize: '15.5px' } }, nm),
            item.amount ? el('span', { className: 'muted', style: { fontSize: '13px' } }, item.amount) : null,
            statusBadge
          ),
          el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '2px' } },
            [
              storageDisplay(item.storage_location || '冷藏'),
              item.expiry_date ? `${t('到期 ', 'Exp ')}${String(item.expiry_date).slice(0, 10)}` : null,
              item.notes || null,
            ].filter(Boolean).join(' · ')
          )
        ),
        el('button', {
          className: 'btn sm tonal',
          onClick: async e => {
            e.stopPropagation();
            try {
              await api(`/api/fridge/items/${item.id}/consume`, { method: 'POST' });
              toast(t(`已消耗「${nm}」`, `Consumed "${nm}"`));
              loadData();
            } catch (err) { toast(err); }
          }
        }, t('✓ 吃完', '✓ Used'))
      ));
    });
  }

  async function loadData() {
    if (!state.kitchenId) return;
    try {
      if (state.stockMode === 'staples') {
        stockState.staples = (await api(`/api/staples?kitchenId=${state.kitchenId}`)) || [];
      } else {
        stockState.items = (await api(`/api/fridge/items?kitchenId=${state.kitchenId}`)) || [];
      }
      renderItems();
    } catch (e) {
      toast(e);
    }
  }

  renderTopBar();
  await loadData();
}

function openStockItemActionSheet(item, name, onChanged) {
  openSheet((panel, close) => {
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, name),
      el('div', { style: { display: 'flex', flexDirection: 'column', gap: '8px' } },
        el('button', {
          className: 'btn tonal',
          onClick: () => { close(); searchRecipesByKeyword(name); }
        }, t(`🍲 搜索用「${name}」做的菜谱`, `🍲 Find recipes using "${name}"`)),
        el('button', {
          className: 'btn',
          onClick: () => { close(); openAddStockSheet(item, onChanged); }
        }, t('✏️ 编辑数量 / 保质期 / 位置', '✏️ Edit quantity / expiry / storage')),
        el('button', {
          className: 'btn',
          onClick: () => {
            close();
            openStapleEditor({ name, ingredient_id: item.ingredient_id, brand: '', notes: item.notes || '', images: [] }, onChanged);
          }
        }, t('★ 存为厨房常备好物', '★ Save as Kitchen Staple')),
        el('button', {
          className: 'btn danger',
          onClick: async () => {
            try {
              await api(`/api/fridge/items/${item.id}`, { method: 'DELETE' });
              toast(t('已删除', 'Deleted'));
              close();
              if (onChanged) onChanged();
            } catch (e) { toast(e); }
          }
        }, t('🗑 删除该库存记录', '🗑 Delete item'))
      )
    );
  });
}

export function openAddStockSheet(existing, onSaved) {
  if (!state.kitchenId) { toast(t('请先登录并选择厨房', 'Please select a kitchen first')); return; }
  const isEdit = Boolean(existing?.id);
  openSheet((panel, close) => {
    const nameInp = el('input', {
      className: 'field-input',
      value: existing?.ingredient?.name || existing?.name || '',
      disabled: isEdit,
      placeholder: t('食材名称，如：西红柿、鲜牛奶、排骨', 'Ingredient name, e.g. Eggs, Milk')
    });
    const amtInp = el('input', { className: 'field-input', value: existing?.amount || '', placeholder: t('数量/规格，如：2盒、500g', 'Amount, e.g. 500g, 1 pack') });
    const locSel = el('select', { className: 'field-input' },
      ...STORAGE_ZONES.map(z => el('option', { value: z, selected: (existing?.storage_location || state.stockStorageFilter || '冷藏') === z }, storageDisplay(z)))
    );
    const expInp = el('input', { className: 'field-input', type: 'date', value: existing?.expiry_date ? String(existing.expiry_date).slice(0, 10) : '' });
    const noteInp = el('input', { className: 'field-input', value: existing?.notes || '', placeholder: t('备注（选填）', 'Notes (optional)') });

    // 输入名称或切换温区时自动推算保质期
    const autoEstimateExpiry = async () => {
      if (isEdit || expInp.value || !nameInp.value.trim()) return;
      try {
        const est = await api('/api/fridge/ingredients/estimate', {
          method: 'POST',
          body: { name: nameInp.value.trim(), storage: locSel.value }
        });
        const days = est?.estimated_days ?? est?.days;
        if (days > 0) {
          const d = new Date(Date.now() + days * 86400000);
          expInp.value = d.toISOString().slice(0, 10);
        }
      } catch {}
    };
    nameInp.addEventListener('blur', autoEstimateExpiry);
    locSel.addEventListener('change', () => { if (!isEdit) { expInp.value = ''; autoEstimateExpiry(); } });

    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '8px' } }, isEdit ? t('编辑库存食材', 'Edit Stock Item') : t('添加食材入库', 'Add to Fridge')),
      el('label', { className: 'field-label' }, t('食材名称 *', 'Ingredient *')), nameInp,
      el('label', { className: 'field-label' }, t('数量 / 余量', 'Quantity')), amtInp,
      el('label', { className: 'field-label' }, t('存放位置', 'Storage Location')), locSel,
      el('label', { className: 'field-label' }, t('预计到期日（自动估算，可手改）', 'Expiry Date')), expInp,
      el('label', { className: 'field-label' }, t('备注', 'Notes')), noteInp,
      el('button', {
        className: 'btn primary', style: { width: '100%', marginTop: '14px' },
        onClick: async () => {
          const nm = nameInp.value.trim();
          if (!nm) { toast(t('请输入食材名称', 'Enter ingredient name')); return; }
          try {
            let ingId = existing?.ingredient_id;
            if (!ingId) {
              const ing = await api('/api/fridge/ingredients', { method: 'POST', body: { name: nm } });
              ingId = ing.id;
            }
            const payload = {
              kitchen_id: state.kitchenId,
              ingredient_id: ingId,
              amount: amtInp.value.trim() || '1份',
              storage_location: locSel.value,
              expiry_date: expInp.value || null,
              notes: noteInp.value.trim(),
            };
            if (isEdit) {
              await api(`/api/fridge/items/${existing.id}`, { method: 'PUT', body: payload });
            } else if (existing?.staple_id) {
              await api(`/api/staples/${existing.staple_id}/stock`, { method: 'POST', body: payload });
            } else {
              await api('/api/fridge/items', { method: 'POST', body: payload });
            }
            toast(t('已存入冰箱！', 'Saved to fridge!'));
            close();
            if (onSaved) onSaved();
          } catch (e) { toast(e); }
        }
      }, t('保存入库', 'Save'))
    );
  });
}

/* ==================== iPhone 拍小票 / 拍食材 AI 识别入库 ==================== */
export function openReceiptCameraFlow(onSaved) {
  if (!state.kitchenId) { toast(t('请先登录并选择厨房', 'Please sign in first')); return; }

  openSheet((panel, close) => {
    const startScan = async (camera, mode = 'receipt') => {
      close();
      const rawFile = await pickImageFile({ camera });
      if (!rawFile) return;

      openOverlay(t('📷 AI 识别入库', '📷 AI Receipt Scan'), async (body, closeOverlay) => {
        body.replaceChildren(el('div', { className: 'empty-box' },
          el('div', { style: { fontSize: '28px', marginBottom: '8px' } }, '✨'),
          el('strong', {}, t('正在压缩照片并调用 AI 识别食材清单…', 'Recognizing items with AI…')),
          el('p', { className: 'muted', style: { fontSize: '12.5px' } }, t('通常需要 4～10 秒，请稍候', 'Usually takes 4–10 seconds'))
        ));
        try {
          const jpg = await compressImage(rawFile, 1800, 0.85);
          const fd = new FormData();
          fd.append('image', jpg, jpg.name);
          const recognized = await api(`/api/receipts/recognize?kitchenId=${state.kitchenId}&mode=${mode}`, {
            method: 'POST',
            formData: fd,
          });
          if (!Array.isArray(recognized) || !recognized.length) {
            body.replaceChildren(el('div', { className: 'empty-box' }, t('未识别出食材，请换一张更清晰的小票或实物照重试', 'No items recognized, please retry with a clearer photo')));
            return;
          }

          const rows = recognized.map(it => ({ ...it, checked: true }));
          const listBox = el('div');
          const drawRows = () => {
            listBox.replaceChildren(...rows.map(r => el('div', { className: 'paper-card', style: { display: 'flex', flexDirection: 'column', gap: '6px' } },
              el('div', { className: 'row-between' },
                el('label', { className: 'row-center', style: { fontWeight: '750', flex: '1' } },
                  el('input', { type: 'checkbox', checked: r.checked, onChange: e => { r.checked = e.target.checked; } }),
                  el('input', { className: 'field-input', style: { padding: '6px 9px' }, value: r.name || '', onInput: e => { r.name = e.target.value; } })
                )
              ),
              el('div', { className: 'row-center' },
                el('input', { className: 'field-input', style: { flex: '1', padding: '6px 9px' }, value: r.quantity || '', placeholder: t('数量', 'Qty'), onInput: e => { r.quantity = e.target.value; } }),
                el('select', { className: 'field-input', style: { flex: '1', padding: '6px 9px' }, onChange: e => { r.storage = e.target.value; } },
                  ...STORAGE_ZONES.map(z => el('option', { value: z, selected: (r.storage || '冷藏') === z }, storageDisplay(z)))
                ),
                el('input', { className: 'field-input', type: 'number', style: { width: '76px', padding: '6px 8px' }, value: r.estimated_days ?? 7, onInput: e => { r.estimated_days = Number(e.target.value) || 7; } })
              )
            )));
          };
          drawRows();

          body.replaceChildren(
            el('div', { className: 'section-title' }, t(`已识别 ${rows.length} 项食材（可勾选/微调后一键入库，右侧数字为保质天数）`, `Recognized ${rows.length} items`)),
            listBox,
            el('div', { style: { padding: '8px 12px 24px' } },
              el('button', {
                className: 'btn primary', style: { width: '100%' },
                onClick: async () => {
                  const chosen = rows.filter(r => r.checked && (r.name || '').trim());
                  if (!chosen.length) { toast(t('请至少勾选一项', 'Select at least one item')); return; }
                  try {
                    const count = await api('/api/receipts/import', {
                      method: 'POST',
                      body: {
                        request_id: crypto.randomUUID(),
                        kitchen_id: state.kitchenId,
                        items: chosen,
                      }
                    });
                    toast(t(`🎉 成功将 ${count} 项食材存入冰箱！`, `🎉 Imported ${count} items!`));
                    closeOverlay();
                    if (onSaved) onSaved();
                  } catch (e) { toast(e); }
                }
              }, t('✓ 一键存入当前冰箱', '✓ Import to Fridge'))
            )
          );
        } catch (e) {
          body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
        }
      });
    };

    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('📷 AI 拍照入库', '📷 AI Photo Stocking')),
      el('div', { style: { display: 'flex', flexDirection: 'column', gap: '8px' } },
        el('button', { className: 'btn primary', onClick: () => startScan(true, 'receipt') }, t('📷 拍摄超市买菜小票', '📷 Take Photo of Grocery Receipt')),
        el('button', { className: 'btn tonal', onClick: () => startScan(true, 'item') }, t('🥦 直接拍食材实物识别', '🥦 Take Photo of Ingredients')),
        el('button', { className: 'btn', onClick: () => startScan(false, 'receipt') }, t('🖼 从相册选择小票截图 / 照片', '🖼 Choose Receipt from Photos'))
      )
    );
  });
}

/* ==================== 结构化「★ 常备好物」详情档案卡与编辑页 ==================== */
export async function openStapleDetail(stapleId, onChanged) {
  openOverlay(t('厨房常用品', 'Kitchen Staple'), async (body, close, head) => {
    try {
      const s = await api(`/api/staples/${stapleId}`);
      if (s.editable) {
        head.appendChild(el('button', {
          className: 'btn sm tonal',
          onClick: () => { close(); openStapleEditor(s, onChanged); }
        }, t('编辑', 'Edit')));
      }
      const linkedBox = el('div', { style: { fontSize: '15px', color: s.ingredient_id ? 'var(--ink)' : 'var(--muted)' } },
        s.ingredient_id ? `#${s.ingredient_id}` : t('未关联标准食材', 'Not linked'));
      if (s.ingredient_id) {
        api(`/api/fridge/ingredients/${s.ingredient_id}`).then(ing => {
          if (ing?.name) linkedBox.textContent = `${ing.name}${ing.category ? `（${ing.category}）` : ''}`;
        }).catch(() => {});
      }

      const purchaseLinks = (s.purchase_links || s.purchaseLinks || []).filter(l => l && l.url);

      body.replaceChildren(
        el('div', { className: 'paper-card', style: { background: 'var(--pale)', color: 'var(--primary-dark)', fontSize: '12.5px', fontWeight: '700' } },
          t('★ 厨房常备档案 · 记录常买同款，方便家人照图回购或一键补入库存', '★ Kitchen Staple Profile · Keep exact brands & photos for easy restocking')
        ),
        el('div', { className: 'paper-card' },
          el('div', { className: 'field-label', style: { marginTop: '0' } }, t('常用品名称', 'Item Name')),
          el('div', { style: { fontSize: '20px', fontWeight: '800', marginBottom: '10px' } }, s.name),
          el('div', { className: 'field-label' }, t('品牌与规格', 'Brand & Size')),
          el('div', { className: 'field-desc' }, t('认准的品牌、系列或净含量规格', 'Preferred brand or package size')),
          el('div', { style: { fontSize: '15.5px', color: s.brand ? 'var(--ink)' : 'var(--muted)', marginBottom: '10px' } }, s.brand || t('未填写品牌与规格', 'No brand specified')),
          el('div', { className: 'field-label' }, t('关联标准食材', 'Linked Standard Ingredient')),
          el('div', { className: 'field-desc' }, t('用于一键“补入库存”时自动匹配分类与保质期，并联动菜谱配菜', 'Auto-fills category & shelf life when restocking')),
          linkedBox,
          el('div', { className: 'field-label' }, t('用途与购买备注', 'Usage & Buying Notes')),
          el('div', { className: 'field-desc' }, t('常买渠道、用途区别或回购提醒', 'Where to buy or cooking tips')),
          el('div', { style: { fontSize: '15.5px', whiteSpace: 'pre-wrap', color: s.notes ? 'var(--ink)' : 'var(--muted)' } }, s.notes || t('未填写用途与购买备注', 'No notes'))
        ),
        el('div', { className: 'paper-card' },
          el('div', { className: 'field-label', style: { marginTop: '0' } }, t('🛒 外卖 / 店铺 / 网购链接', '🛒 Shop, Delivery & Online Links')),
          el('div', { className: 'field-desc', style: { marginBottom: '8px' } }, t('保存常买店铺或商品链接，缺货时一键直达回购同款', 'Direct links to reorder the exact item')),
          purchaseLinks.length
            ? el('div', { style: { display: 'flex', flexDirection: 'column', gap: '8px' } },
                ...purchaseLinks.map(lk => el('a', {
                  href: lk.url,
                  target: '_blank',
                  rel: 'noopener noreferrer',
                  style: {
                    display: 'block',
                    textDecoration: 'none',
                    color: 'var(--ink)',
                    background: 'var(--surface-alt)',
                    border: '1px solid var(--outline-soft)',
                    borderRadius: '12px',
                    padding: '9px 11px'
                  }
                },
                  el('div', { className: 'row-between' },
                    el('strong', { style: { fontSize: '14.5px', color: 'var(--primary-dark)' } }, `🏪 ${lk.title || lk.url} ↗`),
                    lk.source ? el('span', { className: 'chip', style: { padding: '2px 8px', fontSize: '11px' } }, lk.source) : null
                  ),
                  lk.notes ? el('div', { style: { fontSize: '12.5px', marginTop: '4px', whiteSpace: 'pre-wrap' } }, lk.notes) : null,
                  el('div', { className: 'muted', style: { fontSize: '11.5px', marginTop: '3px', wordBreak: 'break-all' } }, lk.url)
                ))
              )
            : el('div', { className: 'muted', style: { fontSize: '14px' } }, t('未添加购买链接（点击右上角“编辑”可粘贴淘宝/京东/美团/山姆/盒马链接）', 'No purchase links added yet'))
        ),
        (s.images || []).length ? el('div', { className: 'paper-card' },
          el('div', { className: 'field-label', style: { marginTop: '0', marginBottom: '8px' } }, t('包装与实物照片（点击可看完整大图）', 'Package Photos (tap to zoom)')),
          ...(s.images || []).map(u => el('img', {
            src: mediaUrl(u),
            style: { width: '100%', maxHeight: '260px', objectFit: 'contain', background: 'var(--surface-alt)', borderRadius: '12px', marginBottom: '8px', cursor: 'pointer' },
            onClick: () => showFullPhoto(u)
          }))
        ) : null,
        el('div', { style: { padding: '4px 12px 20px', display: 'flex', flexDirection: 'column', gap: '8px' } },
          el('button', {
            className: 'btn primary',
            onClick: () => {
              close();
              openAddStockSheet({ name: s.name, ingredient_id: s.ingredient_id, staple_id: s.id }, onChanged);
            }
          }, t('＋ 补入当前冰箱库存', '＋ Restock to Fridge')),
          el('div', { className: 'row-center' },
            el('button', {
              className: 'btn', style: { flex: '1' },
              onClick: async () => {
                try {
                  const res = await api(`/api/staples/${s.id}/public-share`, { method: 'POST' });
                  const url = location.origin + res.path;
                  if (navigator.share) await navigator.share({ title: s.name, url });
                  else { await navigator.clipboard.writeText(`${s.name} ${url}`); toast(t('常备品分享链接已复制！', 'Share link copied!')); }
                } catch (e) { toast(e); }
              }
            }, t('🔗 分享外链', '🔗 Share Link')),
            s.editable ? el('button', {
              className: 'btn danger',
              onClick: async () => {
                if (!confirm(t('删除这项常备用品？', 'Delete this staple?'))) return;
                await api(`/api/staples/${s.id}`, { method: 'DELETE' });
                toast(t('已删除', 'Deleted'));
                close();
                if (onChanged) onChanged();
              }
            }, t('删除', 'Delete')) : null
          )
        )
      );
    } catch (e) {
      body.replaceChildren(el('div', { className: 'empty-box' }, e.message));
    }
  });
}

export function openStapleEditor(existing, onSaved) {
  let images = [...(existing?.images || [])];
  let purchaseLinks = [...(existing?.purchase_links || existing?.purchaseLinks || [])].map(l => ({
    title: l.title || '',
    url: l.url || '',
    source: l.source || '',
    notes: l.notes || ''
  }));
  openOverlay(existing?.id ? t('编辑常用品', 'Edit Staple') : t('新增常用品', 'New Staple'), (body, close, head) => {
    const nameInp = el('input', { className: 'field-input', value: existing?.name || '', placeholder: t('例如：头道生抽、五常大米、无盐黄油', 'e.g. Light soy sauce, Unsalted butter') });
    const brandInp = el('input', { className: 'field-input', value: existing?.brand || '', placeholder: t('例如：千禾御藏 180天 500ml', 'e.g. Kikkoman 500ml') });
    const notesInp = el('textarea', { className: 'field-textarea', value: existing?.notes || '', placeholder: t('例如：山姆/盒马常买，炒菜提鲜用这款，别买成老抽', 'Where to buy & notes') });
    const linksHost = el('div');
    const photosHost = el('div');

    const openLinkModal = (editIdx = -1) => {
      const cur = editIdx >= 0 ? purchaseLinks[editIdx] : null;
      openSheet((panel, closeSheet) => {
        const rawUrlInp = el('textarea', {
          className: 'field-textarea',
          value: cur?.url || '',
          placeholder: t('直接粘贴淘宝/天猫/京东/拼多多/美团/盒马/山姆/点评分享文本或 http(s) 链接', 'Paste shop/delivery share text or http(s) URL')
        });
        const titleInp = el('input', {
          className: 'field-input',
          value: cur?.title || '',
          placeholder: t('店铺或商品名称（可留空自动提取）', 'Shop or item title (optional)')
        });
        const linkNoteInp = el('input', {
          className: 'field-input',
          value: cur?.notes || '',
          placeholder: t('备注（选填，如：买500ml玻璃瓶装 / 满2件包邮）', 'Notes (optional, e.g. 500ml glass bottle)')
        });
        panel.append(
          el('strong', { style: { fontSize: '17px', display: 'block', marginBottom: '8px' } },
            editIdx >= 0 ? t('编辑购买链接', 'Edit Purchase Link') : t('添加外卖 / 店铺 / 网购链接', 'Add Purchase Link')),
          el('label', { className: 'field-label' }, t('分享口令文本或网址 *', 'Share Text or URL *')),
          rawUrlInp,
          el('label', { className: 'field-label' }, t('链接标题（选填）', 'Title (optional)')),
          titleInp,
          el('label', { className: 'field-label' }, t('规格/回购备注（选填）', 'Notes (optional)')),
          linkNoteInp,
          el('button', {
            className: 'btn primary',
            style: { width: '100%', marginTop: '12px' },
            onClick: () => {
              const raw = rawUrlInp.value.trim();
              const m = raw.match(/https?:\/\/[^\s<>"，。！？；（）]+/i);
              if (!m) {
                toast(t('请粘贴包含 http:// 或 https:// 的有效链接', 'Please enter a valid http(s) URL'));
                return;
              }
              const cleanUrl = m[0].replace(/[.,!;:）)]+$/, '');
              let autoTitle = titleInp.value.trim();
              if (!autoTitle) {
                const rest = raw.replace(m[0], '').replace(/[【】\[\]「」]/g, ' ').trim();
                autoTitle = rest ? rest.split(/\n/)[0].trim().slice(0, 80) : (nameInp.value.trim() || cleanUrl);
              }
              const entry = {
                title: autoTitle,
                url: cleanUrl,
                source: cur?.source || '',
                notes: linkNoteInp.value.trim()
              };
              if (editIdx >= 0) purchaseLinks[editIdx] = entry;
              else purchaseLinks.push(entry);
              drawLinks();
              closeSheet();
            }
          }, t('确定', 'Done'))
        );
      });
    };

    const drawLinks = () => {
      linksHost.replaceChildren(
        ...purchaseLinks.map((lk, idx) => el('div', {
          style: {
            background: 'var(--surface-alt)',
            border: '1px solid var(--outline-soft)',
            borderRadius: '12px',
            padding: '8px 10px',
            marginBottom: '8px'
          }
        },
          el('div', { className: 'row-between' },
            el('strong', { style: { fontSize: '14px' } }, `🏪 ${lk.title || lk.url}`),
            el('div', { style: { display: 'flex', gap: '4px' } },
              el('button', { className: 'btn sm', onClick: () => openLinkModal(idx) }, t('编辑', 'Edit')),
              el('button', { className: 'btn sm danger', onClick: () => { purchaseLinks.splice(idx, 1); drawLinks(); } }, t('移除', 'Remove'))
            )
          ),
          lk.notes ? el('div', { className: 'muted', style: { fontSize: '12px', marginTop: '2px' } }, lk.notes) : null,
          el('div', { className: 'muted', style: { fontSize: '11.5px', marginTop: '2px', wordBreak: 'break-all' } }, lk.url)
        )),
        purchaseLinks.length < 20 ? el('button', {
          className: 'btn sm',
          onClick: () => openLinkModal(-1)
        }, t('＋ 添加外卖 / 店铺 / 网购链接', '＋ Add shop / online link')) : null
      );
    };
    drawLinks();

    const drawPhotos = () => {
      photosHost.replaceChildren(
        ...images.map((u, idx) => el('div', { style: { marginBottom: '10px' } },
          el('img', { src: mediaUrl(u), style: { width: '100%', maxHeight: '200px', objectFit: 'contain', background: 'var(--surface-alt)', borderRadius: '12px' } }),
          el('button', { className: 'btn sm danger', style: { marginTop: '4px' }, onClick: () => { images.splice(idx, 1); drawPhotos(); } }, t('移除照片', 'Remove'))
        )),
        images.length < 6 ? el('div', { className: 'row-center' },
          el('button', {
            className: 'btn sm',
            onClick: async () => {
              const f = await pickImageFile({ camera: true });
              if (!f) return;
              try { toast(t('正在上传…', 'Uploading…')); images.push(await uploadPhotoFile(f, 'inventory')); drawPhotos(); } catch (e) { toast(e); }
            }
          }, t('📷 拍包装照', '📷 Camera')),
          el('button', {
            className: 'btn sm',
            onClick: async () => {
              const f = await pickImageFile({ camera: false });
              if (!f) return;
              try { toast(t('正在上传…', 'Uploading…')); images.push(await uploadPhotoFile(f, 'inventory')); drawPhotos(); } catch (e) { toast(e); }
            }
          }, t('🖼 从相册选图', '🖼 Photos'))
        ) : null
      );
    };
    drawPhotos();

    const saveBtn = el('button', {
      className: 'btn primary sm',
      onClick: async () => {
        if (!nameInp.value.trim() || !images.length) {
          toast(t('请填写常用品名称并至少添加 1 张照片', 'Please enter a name and add at least 1 photo'));
          return;
        }
        try {
          await api('/api/staples', {
            method: 'POST',
            body: {
              id: existing?.id || undefined,
              kitchen_id: existing?.kitchen_id || state.kitchenId,
              ingredient_id: existing?.ingredient_id || null,
              name: nameInp.value.trim(),
              brand: brandInp.value.trim(),
              notes: notesInp.value.trim(),
              images,
              purchase_links: purchaseLinks,
            }
          });
          toast(t('常备用品已保存！', 'Staple saved!'));
          close();
          if (onSaved) onSaved();
        } catch (e) { toast(e); }
      }
    }, t('保存', 'Save'));
    head.appendChild(saveBtn);

    body.append(
      el('div', { className: 'section-title' }, t('记录家里认准的品牌调料、粮油或常买好物，下次谁去买菜都不会买错同款。', 'Save exact brands & package photos so anyone shopping buys the right item.')),
      el('div', { className: 'paper-card' },
        el('label', { className: 'field-label', style: { marginTop: '0' } }, t('常用品名称 *', 'Item Name *')), nameInp,
        el('label', { className: 'field-label' }, t('品牌与规格', 'Brand & Size')),
        el('div', { className: 'field-desc' }, t('认准的品牌、系列或净含量规格', 'Preferred brand or package size')), brandInp,
        el('label', { className: 'field-label' }, t('用途与购买备注', 'Usage & Buying Notes')),
        el('div', { className: 'field-desc' }, t('常买渠道、用途区别或回购提醒', 'Where to buy or cooking tips')), notesInp,
        el('label', { className: 'field-label' }, t('外卖 / 店铺 / 网购链接（选填）', 'Shop, Delivery & Online Links (optional)')),
        el('div', { className: 'field-desc' }, t('可直接粘贴淘宝/京东/拼多多/美团/山姆/盒马分享文本或链接', 'Paste Taobao/JD/delivery share text or URL')),
        linksHost,
        el('label', { className: 'field-label' }, t('包装与实物照片 *（最多6张）', 'Package Photos * (up to 6)')),
        el('div', { className: 'field-desc' }, t('拍一张正面包装或瓶身，家人买菜时一眼就能对上', 'Snap the front label so family can spot it easily')),
        photosHost
      )
    );
  });
}
