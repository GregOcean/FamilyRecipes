import {
  state, t, api, el, toast, mediaUrl, isLoggedIn, setLanguage,
  saveSession, clearSession, getSavedAccounts, removeSavedAccount, switchToSavedAccount,
  openSheet, openOverlay, showFullPhoto, pickImageFile, uploadPhotoFile
} from './api.js';
import { openRecipeDetail } from './recipes.js';
import { openStapleDetail } from './stock.js';
import { openMealDetailById } from './meals.js';
import {
  openRecipeCollectionPage, openCookingRecordsPage, openAchievementsPage, openBrowseHistoryPage,
  openFriendsPage, openGroupsManagePage, openKitchensManagePage, openMyQrCardSheet, openQrScannerPage,
  openBatchImportPage, openTrashPage, openGuidePage, openSettingsPage
} from './drawer_pages.js';

const LINK_RE = /familyrecipes:\/\/(meal|recipe|staple|memo)\/([1-9][0-9]*)/;
const MENTION_RE = /@\[([^\]]{1,80})\]\(familyrecipes:\/\/user\/([1-9][0-9]*)\)/g;

function plainChatText(raw) {
  return (raw || '').replace(MENTION_RE, '@$1');
}

export async function refreshUnreadCount(onBadgeUpdate) {
  if (!isLoggedIn()) {
    state.unreadTotal = 0;
    if (onBadgeUpdate) onBadgeUpdate(0);
    return;
  }
  try {
    const [groups, invites] = await Promise.all([
      api('/api/groups/list', { silent401: true }),
      api('/api/friends/invitations', { silent401: true }).catch(() => []),
    ]);
    const gUnread = (groups || []).reduce((acc, g) => acc + Number(g.unread_count || 0), 0);
    state.unreadTotal = gUnread + (Array.isArray(invites) ? invites.length : 0);
    if (onBadgeUpdate) onBadgeUpdate(state.unreadTotal);
  } catch {}
}

/* ==================== 消息页（家庭群聊 + 好友申请 + 富卡片跳转） ==================== */
export async function renderMessagesTab(container) {
  container.classList.remove('no-scroll');
  container.replaceChildren(el('div', { className: 'empty-box' }, t('正在加载消息…', 'Loading chats…')));

  async function load() {
    try {
      const [groups, invites] = await Promise.all([
        api('/api/groups/list'),
        api('/api/friends/invitations').catch(() => []),
      ]);
      const q = (state.messageQuery || '').trim().toLowerCase();
      const visibleGroups = (groups || [])
        .filter(g => !g.personal)
        .filter(g => !q || (g.name || '').toLowerCase().includes(q) || plainChatText(g.last_message?.content || '').toLowerCase().includes(q));

      container.replaceChildren();

      // 顶部快捷操作条：新建家庭群 / 搜索添加好友 / 扫码加好友
      container.appendChild(el('div', { className: 'h-strip', style: { paddingTop: '6px' } },
        el('button', { className: 'capsule solid', onClick: () => openCreateGroupSheet(load) }, t('＋ 创建家庭群/共享厨房', '＋ New Family Group')),
        el('button', { className: 'capsule', onClick: () => openQrScannerPage(load) }, t('📷 扫码加好友', '📷 Scan Friend QR')),
        el('button', { className: 'capsule', onClick: () => openAddFriendSheet(load) }, t('👤 搜邮箱/昵称加好友', '👤 Search Friend'))
      ));

      // 好友邀请提醒横幅
      if (Array.isArray(invites) && invites.length) {
        invites.forEach(inv => {
          container.appendChild(el('div', { className: 'paper-card', style: { background: 'var(--pale)' } },
            el('div', { className: 'row-between' },
              el('strong', {}, `${inv.username || inv.email || '#' + inv.sender_id} ${t('请求添加你为好友', 'sent a friend request')}`),
              el('div', { className: 'row-center' },
                el('button', {
                  className: 'btn sm primary',
                  onClick: async () => {
                    await api(`/api/friends/invitations/${inv.sender_id || inv.id}/respond`, { method: 'POST', body: { accept: true } });
                    toast(t('已通过好友申请', 'Friend added'));
                    load();
                  }
                }, t('同意', 'Accept')),
                el('button', {
                  className: 'btn sm',
                  onClick: async () => {
                    await api(`/api/friends/invitations/${inv.sender_id || inv.id}/respond`, { method: 'POST', body: { accept: false } });
                    load();
                  }
                }, t('忽略', 'Ignore'))
              )
            )
          ));
        });
      }

      if (!visibleGroups.length) {
        container.appendChild(el('div', { className: 'empty-box' },
          el('p', {}, t('还没有加入家庭群聊。创建一个家庭群并勾选“同步创建共享厨房”，就能和家人一起点菜、写冰箱公告板啦！', 'No family groups yet. Create a group to share a kitchen, meal stickers, and fridge board!')),
          el('button', { className: 'btn primary sm', onClick: () => openCreateGroupSheet(load) }, t('＋ 创建家庭群', '＋ Create Family Group'))
        ));
        return;
      }

      visibleGroups.forEach(g => {
        const unread = Number(g.unread_count || 0);
        const last = g.last_message;
        const isLastRecalled = last && (last.recalled || last.recalled_at || (last.content === '' && last.message_type === 'text'));
        const preview = isLastRecalled
          ? (Number(last.sender_id) === state.userId ? t('你撤回了一条消息', 'You recalled a message') : t(`${last.sender?.username || ''}撤回了一条消息`, 'Message recalled'))
          : last?.message_type === 'sticker'
            ? t('[图片]', '[Photo]')
            : last
              ? plainChatText(last.content || '').replace(LINK_RE, '').replace(/\s+/g, ' ').trim() || t('[分享卡片]', '[Card]')
              : t(`${g.member_count || 1} 位家庭成员`, `${g.member_count || 1} members`);

        container.appendChild(el('div', {
          className: 'paper-card',
          style: { display: 'flex', alignItems: 'center', gap: '12px', cursor: 'pointer' },
          onClick: () => openGroupChat(g.id, g.name, () => load())
        },
          el('div', {
            style: {
              width: '46px', height: '46px', borderRadius: '15px', background: 'var(--pale)',
              color: 'var(--primary-dark)', display: 'grid', placeItems: 'center', fontWeight: '800', fontSize: '18px', flexShrink: '0'
            }
          }, (g.name || '家').slice(0, 1)),
          el('div', { style: { flex: '1', minWidth: '0' } },
            el('div', { className: 'row-between' },
              el('strong', { style: { fontSize: '16px' } }, g.name),
              unread > 0 ? el('span', { className: 'reason-badge', style: { background: 'var(--danger)', color: '#fff' } }, unread > 99 ? '99+' : String(unread)) : null
            ),
            el('div', { className: 'muted', style: { fontSize: '13px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', marginTop: '2px' } }, preview)
          )
        ));
      });
    } catch (e) {
      container.replaceChildren(el('div', { className: 'empty-box' }, e.message));
    }
  }

  await load();
}

function openCreateGroupSheet(onDone) {
  openSheet((panel, close) => {
    const nameInp = el('input', { className: 'field-input', placeholder: t('群名称，如：幸福一家人', 'Group name, e.g. Our Family') });
    const kitchenChk = el('input', { type: 'checkbox', checked: true });
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('创建家庭群与共享厨房', 'Create Family Group & Kitchen')),
      nameInp,
      el('label', { className: 'row-center', style: { margin: '10px 0 14px', fontSize: '14px' } },
        kitchenChk,
        el('span', {}, t('同时创建该群专属的共享厨房', 'Also create a shared kitchen for this group'))
      ),
      el('button', {
        className: 'btn primary', style: { width: '100%' },
        onClick: async () => {
          const nm = nameInp.value.trim();
          if (!nm) return;
          try {
            await api('/api/groups/create', {
              method: 'POST',
              body: { name: nm, create_kitchen: kitchenChk.checked, kitchen_name: nm + t('的厨房', ' Kitchen') }
            });
            toast(t('家庭群已创建！', 'Family group created!'));
            window.dispatchEvent(new CustomEvent('fr:reload-kitchens'));
            close();
            if (onDone) onDone();
          } catch (e) { toast(e); }
        }
      }, t('创建', 'Create'))
    );
  });
}

function openAddFriendSheet(onDone) {
  openSheet((panel) => {
    const qInp = el('input', { className: 'field-input', placeholder: t('输入家人/朋友的注册邮箱或用户名搜索', 'Enter email or username') });
    const resBox = el('div', { style: { marginTop: '10px' } });
    const doSearch = async () => {
      const q = qInp.value.trim();
      if (!q) return;
      try {
        const list = (await api(`/api/friends/search?query=${encodeURIComponent(q)}`)) || [];
        if (!list.length) { resBox.replaceChildren(el('div', { className: 'muted' }, t('未找到匹配用户', 'No matching user found'))); return; }
        resBox.replaceChildren(...list.map(u => el('div', { className: 'row-between', style: { padding: '8px 0', borderBottom: '1px solid var(--outline-soft)' } },
          el('div', {}, el('strong', {}, u.username), el('div', { className: 'muted', style: { fontSize: '12px' } }, u.email || '')),
          el('button', {
            className: 'btn sm primary',
            onClick: async () => {
              try {
                await api('/api/friends/add', { method: 'POST', body: { friendId: u.id } });
                toast(t('好友邀请已发送！', 'Friend request sent!'));
                if (onDone) onDone();
              } catch (e) { toast(e); }
            }
          }, t('加好友', 'Add'))
        )));
      } catch (e) { toast(e); }
    };
    panel.append(
      el('strong', { style: { display: 'block', fontSize: '18px', marginBottom: '10px' } }, t('添加好友', 'Add Friend')),
      el('div', { className: 'row-center' }, qInp, el('button', { className: 'btn sm primary', onClick: doSearch }, t('搜索', 'Search'))),
      resBox
    );
  });
}

export function openGroupChat(groupId, groupName, onBackRefresh) {
  let ws = null;
  let pollTimer = null;

  const closeOverlay = openOverlay(groupName || t('家庭群聊', 'Group Chat'), async (body, close, head) => {
    body.style.padding = '0';
    body.style.overflow = 'hidden';

    // 顶栏右侧邀请好友进群按钮
    head.appendChild(el('button', {
      className: 'btn sm',
      onClick: async () => {
        try {
          const friends = (await api('/api/friends/list')) || [];
          openSheet((p, c) => {
            if (!friends.length) { p.appendChild(el('div', { className: 'empty-box' }, t('先在消息页添加家人为好友即可拉入群聊', 'Add friends first to invite them'))); return; }
            p.append(
              el('strong', { style: { display: 'block', marginBottom: '10px' } }, t('邀请好友进群', 'Invite Friend to Group')),
              ...friends.map(fr => {
                const u = fr.friend || fr;
                return el('button', {
                  className: 'btn', style: { width: '100%', marginBottom: '6px' },
                  onClick: async () => {
                    try {
                      await api(`/api/groups/${groupId}/members`, { method: 'POST', body: { userIds: [u.id] } });
                      toast(t('已邀请进群', 'Invited to group'));
                      c();
                    } catch (e) { toast(e); }
                  }
                }, fr.nickname || u.username);
              })
            );
          });
        } catch (e) { toast(e); }
      }
    }, t('＋拉人', '＋Invite')));

    const msgList = el('div', { className: 'chat-messages' });
    const textInp = el('input', { className: 'field-input', placeholder: t('给家人发消息…', 'Message family…') });
    const plusBtn = el('button', {
      className: 'icon-pill-btn',
      style: { width: '38px', height: '38px', fontSize: '20px', fontWeight: '700', color: 'var(--primary)' },
      title: t('发送图片 / 菜谱 / 菜单', 'Send photo / recipe / meal')
    }, '＋');
    const sendBtn = el('button', { className: 'btn primary sm', style: { minHeight: '38px' } }, t('发送', 'Send'));

    const wrap = el('div', { className: 'chat-wrap' },
      msgList,
      el('div', { className: 'chat-composer' }, plusBtn, textInp, sendBtn)
    );
    body.appendChild(wrap);

    let messages = [];
    let closed = false;

    const upsertMessage = incoming => {
      if (!incoming || !incoming.id) return;
      const idx = messages.findIndex(x => Number(x.id) === Number(incoming.id));
      if (idx >= 0) messages[idx] = incoming;
      else {
        messages.push(incoming);
        messages.sort((a, b) => Number(a.id || 0) - Number(b.id || 0));
      }
      renderMessages();
    };

    const sendChatPhoto = async (camera) => {
      const f = await pickImageFile({ camera });
      if (!f) return;
      try {
        toast(t('正在压缩并发送图片…', 'Compressing & sending photo…'));
        // 与 Android 端保持 100% 协议互通：压缩至 1280px quality 0.82，分类为 sticker
        const url = await uploadPhotoFile(f, 'sticker', 1280, 0.82);
        const sent = await api('/api/messages/send', {
          method: 'POST',
          body: { group_id: groupId, content: url, message_type: 'sticker', client_message_id: crypto.randomUUID() }
        });
        if (sent) upsertMessage(sent); else await syncMessages();
      } catch (e) { toast(e); }
    };

    plusBtn.onclick = () => {
      openSheet((panel, closePlus) => {
        const tile = (ico, lbl, fn) => el('button', {
          className: 'drawer-tile',
          onClick: () => { closePlus(); fn(); }
        }, el('span', { style: { fontSize: '20px' } }, ico), el('span', {}, lbl));

        panel.append(
          el('div', { style: { display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: '8px' } },
            tile('🖼️', t('相册图片', 'Photos'), () => sendChatPhoto(false)),
            tile('📷', t('拍照发送', 'Camera'), () => sendChatPhoto(true)),
            tile('📖', t('发菜谱', 'Recipe'), () => openChatShareRecipeSheet(groupId, m => upsertMessage(m))),
            tile('📋', t('发菜单', 'Meal'), () => openChatShareMealSheet(groupId, m => upsertMessage(m)))
          )
        );
      });
    };

    const renderMessages = () => {
      msgList.replaceChildren();
      const nowMs = Date.now();
      messages.forEach(m => {
        if (m.message_type === 'system') {
          msgList.appendChild(el('div', { className: 'muted', style: { alignSelf: 'center', fontSize: '12px', padding: '2px 10px' } }, plainChatText(m.content)));
          return;
        }
        const mine = Number(m.sender_id) === state.userId;
        const senderName = m.sender?.username || m.sender_name || t('成员', 'Member');
        const isRecalled = Boolean(m.recalled || m.recalled_at || ((m.content || '') === '' && m.message_type === 'text'));
        if (isRecalled) {
          msgList.appendChild(el('div', {
            className: 'muted',
            style: { alignSelf: 'center', fontSize: '12.5px', padding: '4px 12px', textAlign: 'center' }
          }, mine ? t('你撤回了一条消息', 'You recalled a message') : t(`${senderName} 撤回了一条消息`, `${senderName} recalled a message`)));
          return;
        }

        const linkMatch = (m.content || '').match(LINK_RE);
        let bubble;
        if (m.message_type === 'sticker') {
          const imgSrc = mediaUrl(m.content);
          bubble = el('img', {
            src: imgSrc,
            className: 'msg-photo',
            loading: 'lazy',
            alt: t('图片', 'Photo'),
            onClick: () => showFullPhoto(imgSrc)
          });
        } else if (linkMatch) {
          const [, kind, targetId] = linkMatch;
          const lines = plainChatText(m.content).replace(LINK_RE, '').split('\n').map(s => s.trim()).filter(Boolean)
            .filter(l => !/^https?:\/\/.*\/api\/upload\//i.test(l));
          const tagMap = {
            meal: t('📋 菜单', '📋 Meal'),
            recipe: t('🍲 菜谱', '🍲 Recipe'),
            staple: t('★ 常备', '★ Staple'),
            memo: t('📌 公告板', '📌 Board'),
          };
          const cleanTitle = (lines[0] || tagMap[kind] || '')
            .replace(/^(菜谱|点菜|备菜|安排菜单|公告板|Recipe|Order|Prep|Menu|Board)[：:]\s*/i, '');
          const summary = lines.slice(1).join(' · ');
          bubble = el('div', {
            className: 'msg-card',
            onClick: () => {
              const idNum = Number(targetId);
              if (kind === 'recipe') openRecipeDetail(idNum);
              else if (kind === 'staple') openStapleDetail(idNum);
              else if (kind === 'meal') openMealDetailById(idNum);
              else if (kind === 'memo') {
                cleanup();
                close();
                window.dispatchEvent(new CustomEvent('fr:switch-kitchen-and-tab', { detail: { kitchenId: idNum, tab: 'meals' } }));
              }
            }
          },
            el('div', { className: 'msg-card-head' },
              el('span', { className: 'msg-card-tag' }, tagMap[kind] || kind),
              el('span', { style: { color: 'var(--primary-dark)', fontWeight: '800', fontSize: '14px' } }, '›')
            ),
            el('div', { style: { fontWeight: '750', fontSize: '14px', lineHeight: '1.3', display: '-webkit-box', WebkitLineClamp: '2', WebkitBoxOrient: 'vertical', overflow: 'hidden' } }, cleanTitle),
            summary ? el('div', { className: 'muted', style: { fontSize: '11.5px', marginTop: '2px', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' } }, summary) : null
          );
        } else {
          bubble = el('div', { className: 'msg-bubble' }, plainChatText(m.content));
        }

        let recallBtn = null;
        if (mine && m.id && m.created_at) {
          const createdMs = new Date(m.created_at).getTime();
          if (Number.isFinite(createdMs) && nowMs - createdMs >= 0 && nowMs - createdMs <= 120000) {
            recallBtn = el('button', {
              className: 'btn sm',
              style: { minHeight: '22px', padding: '1px 8px', fontSize: '11px', marginTop: '3px', color: 'var(--muted)' },
              onClick: async () => {
                try {
                  const updated = await api('/api/messages/recall', {
                    method: 'POST',
                    body: { group_id: groupId, message_id: m.id, groupId, messageId: m.id }
                  });
                  upsertMessage(updated || { ...m, recalled: true, content: '' });
                } catch (e) { toast(e); }
              }
            }, t('撤回', 'Recall'));
          }
        }

        msgList.appendChild(el('div', { className: 'msg-row ' + (mine ? 'mine' : 'theirs') },
          !mine ? el('div', { className: 'msg-sender' }, senderName) : null,
          bubble,
          recallBtn
        ));
      });
      msgList.scrollTop = msgList.scrollHeight;
    };

    const syncMessages = async () => {
      try {
        const list = (await api(`/api/messages/list?groupId=${groupId}&pageNum=1&pageSize=60`)) || [];
        messages = [...list].sort((a, b) => Number(a.id || 0) - Number(b.id || 0));
        renderMessages();
        const lastId = messages[messages.length - 1]?.id;
        if (lastId) {
          api('/api/messages/read', { method: 'POST', body: { groupId, messageId: lastId, group_id: groupId, message_id: lastId } }).catch(() => {});
        }
      } catch {}
    };

    const doSend = async () => {
      const txt = textInp.value.trim();
      if (!txt) return;
      textInp.value = '';
      try {
        const sent = await api('/api/messages/send', {
          method: 'POST',
          body: { group_id: groupId, content: txt, message_type: 'text', client_message_id: crypto.randomUUID() }
        });
        if (sent) upsertMessage(sent); else await syncMessages();
      } catch (e) { toast(e); }
    };
    sendBtn.onclick = doSend;
    textInp.addEventListener('keydown', e => { if (e.key === 'Enter') doSend(); });

    // 建立与后端协议完全一致的 WebSocket 实时订阅（/topic/group/<id>）+ 断线自动重连 + 直接应用推送帧（<50ms 秒达）
    let wsReconnectTimer = null;
    const connectWs = () => {
      if (closed) return;
      try {
        const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
        ws = new WebSocket(`${proto}//${location.host}/ws/chat`);
        ws.onopen = () => {
          ws.send(JSON.stringify({
            command: 'SUBSCRIBE',
            destination: `/topic/group/${groupId}`,
            id: `sub-${groupId}`
          }));
        };
        ws.onmessage = ev => {
          try {
            const pkt = JSON.parse(ev.data);
            if (pkt?.command === 'MESSAGE' && pkt.body) {
              upsertMessage(pkt.body);
              if (pkt.body.id) {
                api('/api/messages/read', { method: 'POST', body: { groupId, messageId: pkt.body.id, group_id: groupId, message_id: pkt.body.id } }).catch(() => {});
              }
              return;
            }
          } catch {}
        };
        ws.onclose = () => {
          if (!closed) {
            clearTimeout(wsReconnectTimer);
            wsReconnectTimer = setTimeout(connectWs, 2000);
          }
        };
      } catch {}
    };
    connectWs();
    pollTimer = setInterval(syncMessages, 12000);

    function cleanup() {
      closed = true;
      clearTimeout(wsReconnectTimer);
      if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
      if (ws) { try { ws.close(); } catch {} ws = null; }
      if (onBackRefresh) onBackRefresh();
    }

    const backBtn = head.querySelector('button');
    if (backBtn) backBtn.onclick = () => { cleanup(); close(); };

    await syncMessages();
  });
  return closeOverlay;
}

function openChatShareRecipeSheet(groupId, onSent) {
  openSheet((panel, close) => {
    const qInp = el('input', { className: 'field-input', placeholder: t('搜索要分享到群里的菜谱…', 'Search recipe to share…') });
    const listBox = el('div', { style: { marginTop: '8px', maxHeight: '260px', overflowY: 'auto' } });
    const run = async () => {
      try {
        const res = await api(`/api/recipes/browse?scope=discovery&keyword=${encodeURIComponent(qInp.value.trim())}&page=1${state.kitchenId ? '&kitchenId=' + state.kitchenId : ''}`);
        const rows = res?.list || res?.items || [];
        listBox.replaceChildren(...rows.map(r => el('div', {
          className: 'paper-card', style: { margin: '0 0 6px', padding: '9px 12px', cursor: 'pointer' },
          onClick: async () => {
            try {
              const msg = await api(`/api/recipes/${r.id}/share-chat`, {
                method: 'POST',
                body: { group_id: groupId, client_message_id: crypto.randomUUID() }
              });
              close();
              if (onSent && msg) onSent(msg);
            } catch (e) { toast(e); }
          }
        }, el('strong', {}, r.name), r.ingredient_preview ? el('div', { className: 'muted', style: { fontSize: '12px' } }, r.ingredient_preview) : null)));
      } catch {}
    };
    qInp.addEventListener('input', run);
    panel.append(el('strong', { style: { display: 'block', marginBottom: '8px' } }, t('发送菜谱到群聊', 'Share Recipe')), qInp, listBox);
    run();
  });
}

function openChatShareMealSheet(groupId, onSent) {
  openSheet(async (panel, close) => {
    panel.appendChild(el('strong', { style: { display: 'block', marginBottom: '8px' } }, t('发送菜单贴纸到群聊', 'Share Meal Sticker')));
    try {
      const meals = state.kitchenId ? ((await api(`/api/meals?kitchenId=${state.kitchenId}`)) || []) : [];
      const active = meals.filter(m => (m.dishes || []).length > 0);
      if (!active.length) {
        panel.appendChild(el('div', { className: 'empty-box' }, t('当前厨房还没有点菜贴纸', 'No meal stickers yet')));
        return;
      }
      panel.append(...active.map(m => el('div', {
        className: 'paper-card', style: { margin: '0 0 6px', padding: '9px 12px', cursor: 'pointer' },
        onClick: async () => {
          try {
            const msg = await api(`/api/meals/${m.id}/share`, {
              method: 'POST',
              body: { group_id: groupId, client_message_id: crypto.randomUUID() }
            });
            close();
            if (onSent && msg) onSent(msg);
          } catch (e) { toast(e); }
        }
      },
        el('strong', {}, `${m.meal_date || ''} ${m.meal || m.title || ''}`),
        el('div', { className: 'muted', style: { fontSize: '12px' } }, (m.dishes || []).map(d => d.name).join('、'))
      )));
    } catch (e) { toast(e); }
  });
}

/* ==================== 我的页（登录/注册/多账号秒切/个人中心/AI用量/问题反馈） ==================== */
export async function renderProfileTab(container, { onSessionChanged } = {}) {
  container.classList.remove('no-scroll');
  container.replaceChildren();

  if (!isLoggedIn()) {
    renderAuthForm(container, onSessionChanged);
    return;
  }

  const avatarImg = mediaUrl(state.userAvatar);
  const statCreated = el('strong', { style: { fontSize: '19px' } }, '—');
  const statFav = el('strong', { style: { fontSize: '19px' } }, '—');
  const statLikes = el('strong', { style: { fontSize: '19px' } }, '—');

  const langSwitch = el('div', { className: 'seg-switch' },
    el('button', {
      className: state.lang === 'zh' ? 'active' : '',
      onClick: () => { setLanguage('zh'); window.dispatchEvent(new CustomEvent('fr:rerender')); }
    }, '中文'),
    el('button', {
      className: state.lang === 'en' ? 'active' : '',
      onClick: () => { setLanguage('en'); window.dispatchEvent(new CustomEvent('fr:rerender')); }
    }, 'EN')
  );

  container.append(
    // 1. 名片卡（含头像更换、昵称编辑、右侧我的二维码名片、可点击的三项菜谱统计）
    el('div', { className: 'paper-card', style: { marginTop: '6px' } },
      el('div', { className: 'row-between' },
        el('div', { className: 'row-center', style: { gap: '12px', flex: '1', minWidth: '0' } },
          el('button', {
            className: 'avatar-btn', style: { width: '56px', height: '56px', borderRadius: '28px', fontSize: '20px' },
            onClick: async () => {
              const f = await pickImageFile({ camera: false });
              if (!f) return;
              try {
                toast(t('正在上传头像…', 'Uploading avatar…'));
                const url = await uploadPhotoFile(f, 'avatar');
                const updated = await api('/api/auth/profile', { method: 'PUT', body: { username: state.userName, avatar: url } });
                saveSession(state.token, updated);
                window.dispatchEvent(new CustomEvent('fr:rerender'));
              } catch (e) { toast(e); }
            }
          }, avatarImg ? el('img', { src: avatarImg }) : (state.userName || '家').slice(0, 1)),
          el('div', {
            style: { flex: '1', minWidth: '0', cursor: 'pointer' },
            onClick: () => {
              const next = prompt(t('修改昵称：', 'Edit nickname:'), state.userName);
              if (!next || !next.trim() || next.trim() === state.userName) return;
              api('/api/auth/profile', { method: 'PUT', body: { username: next.trim() } }).then(u => {
                saveSession(state.token, u);
                toast(t('资料已更新', 'Profile updated'));
                window.dispatchEvent(new CustomEvent('fr:rerender'));
              }).catch(toast);
            }
          },
            el('strong', { style: { fontSize: '19px', display: 'block' } }, state.userName || t('家肴用户', 'User')),
            el('span', { className: 'muted', style: { fontSize: '12.5px' } }, state.userEmail || t('点击修改昵称', 'Tap to edit'))
          )
        ),
        el('button', {
          className: 'icon-pill-btn',
          title: t('我的二维码名片', 'My QR Card'),
          onClick: openMyQrCardSheet
        }, '▦')
      ),
      el('div', { style: { display: 'grid', gridTemplateColumns: 'repeat(3,1fr)', textAlign: 'center', marginTop: '14px', paddingTop: '10px', borderTop: '1px solid var(--outline-soft)' } },
        el('div', { style: { cursor: 'pointer' }, onClick: () => openRecipeCollectionPage('created') }, statCreated, el('div', { className: 'muted', style: { fontSize: '12px' } }, t('我创建的', 'Created'))),
        el('div', { style: { cursor: 'pointer' }, onClick: () => openRecipeCollectionPage('favorites') }, statFav, el('div', { className: 'muted', style: { fontSize: '12px' } }, t('我的收藏', 'Favorites'))),
        el('div', { style: { cursor: 'pointer' }, onClick: () => openRecipeCollectionPage('likes') }, statLikes, el('div', { className: 'muted', style: { fontSize: '12px' } }, t('我爱吃的', 'Liked')))
      )
    ),

    // 2. 分组一：我的烹饪（与 Android 抽屉栏及「我的」页 1:1 完全对齐）
    el('div', { className: 'section-title' }, t('我的烹饪', 'My Cooking')),
    el('div', { className: 'paper-card', style: { padding: '2px 14px' } },
      menuRow('📖 ' + t('我的菜谱', 'My Recipes'), '', () => openRecipeCollectionPage('created')),
      menuRow('⏱ ' + t('做菜记录', 'Cooking Records'), '', () => openCookingRecordsPage()),
      menuRow('🥗 ' + t('口味偏好与忌口', 'Taste Preferences'), '', () => openPreferencesPage()),
      menuRow('🏆 ' + t('烹饪成就', 'Achievements'), '', () => openAchievementsPage()),
      menuRow('🕘 ' + t('最近浏览', 'Browse History'), '', () => openBrowseHistoryPage(), false)
    ),

    // 3. 分组二：家庭与空间（与 Android 抽屉栏完全一致）
    el('div', { className: 'section-title' }, t('家庭与空间', 'Family & Space')),
    el('div', { className: 'paper-card', style: { padding: '2px 14px' } },
      menuRow('👥 ' + t('我的好友', 'My Friends'), '', () => openFriendsPage()),
      menuRow('💬 ' + t('家庭群组', 'Family Groups'), '', () => openGroupsManagePage()),
      menuRow('🏠 ' + t('厨房管理', 'Kitchens'), state.kitchenName, () => openKitchensManagePage(), false)
    ),

    // 4. 分组三：工具与系统（与 Android 抽屉栏完全一致）
    el('div', { className: 'section-title' }, t('工具与系统', 'Tools & System')),
    el('div', { className: 'paper-card', style: { padding: '2px 14px' } },
      menuRow('📥 ' + t('批量导入菜谱', 'Batch Import'), 'JSON', () => openBatchImportPage()),
      menuRow('✨ ' + t('AI 用量统计', 'AI Usage'), '', () => openAiUsagePage()),
      menuRow('🗑 ' + t('最近删除（回收站）', 'Recently Deleted'), '', () => openTrashPage()),
      menuRow('📘 ' + t('使用指南', 'User Guide'), '', () => openGuidePage()),
      menuRow('🐛 ' + t('问题反馈', 'Feedback & Bug Report'), '', () => openFeedbackPage()),
      menuRow('⚙️ ' + t('系统设置（含锁屏推送/备份）', 'Settings (Push & Backup)'), '', () => openSettingsPage(onSessionChanged)),
      menuRow('🔄 ' + t('切换账号', 'Switch Account'), '', () => openAccountSwitchPage(onSessionChanged)),
      menuRow('🚪 ' + t('退出当前账号', 'Sign Out'), '', () => {
        if (!confirm(t('确定退出当前账号吗？（本机仍会记住邮箱方便下次输入）', 'Sign out of current account?'))) return;
        clearSession(false);
        if (onSessionChanged) onSessionChanged();
      }, false, true)
    ),
    el('div', { className: 'muted', style: { textAlign: 'center', fontSize: '12px', padding: '8px 16px 24px' } },
      '家肴 FamilyRecipes Web/iOS PWA · v1.3.3')
  );

  // 异步拉取数量统计
  Promise.all([
    api('/api/recipes/my-created?pageNum=1&pageSize=1', { silent401: true }).catch(() => null),
    api('/api/recipes/my-favorites?pageNum=1&pageSize=1', { silent401: true }).catch(() => null),
    api('/api/recipes/my-likes?pageNum=1&pageSize=1', { silent401: true }).catch(() => null),
  ]).then(([c, f, l]) => {
    if (c) statCreated.textContent = String(c.total ?? 0);
    if (f) statFav.textContent = String(f.total ?? 0);
    if (l) statLikes.textContent = String(l.total ?? 0);
  });
}

function menuRow(title, rightText, onClick, divider = true, danger = false) {
  return el('div', {
    className: 'row-between',
    style: {
      padding: '12px 0',
      borderBottom: divider ? '1px solid var(--outline-soft)' : '0',
      cursor: 'pointer',
      color: danger ? 'var(--danger)' : 'var(--ink)'
    },
    onClick
  },
    el('span', { style: { fontWeight: '650' } }, title),
    el('span', { className: 'muted', style: { fontSize: '13px' } }, `${rightText ? rightText + ' ' : ''}›`)
  );
}

function renderAuthForm(container, onSessionChanged, switchModeOnly = false) {
  let loginMode = true;
  const saved = getSavedAccounts();

  const card = el('div', { className: 'paper-card', style: { marginTop: '12px' } });
  container.appendChild(card);

  const draw = () => {
    const emailInp = el('input', {
      className: 'field-input',
      value: (!switchModeOnly && saved[0]?.email) ? saved[0].email : '',
      placeholder: loginMode ? t('邮箱或用户名', 'Email or username') : t('注册邮箱', 'Email address')
    });
    const userInp = el('input', { className: 'field-input', placeholder: t('昵称（如：妈妈、小明）', 'Nickname') });
    const passInp = el('input', { className: 'field-input', type: 'password', placeholder: t('密码（至少6位，含字母/数字/符号中两种）', 'Password') });
    const codeInp = el('input', { className: 'field-input', placeholder: t('6位邮箱验证码', '6-digit email code'), maxLength: 6 });

    const sendCodeBtn = el('button', {
      className: 'btn sm tonal', style: { minHeight: '42px', flexShrink: '0' },
      onClick: async () => {
        const em = emailInp.value.trim();
        if (!em.includes('@')) { toast(t('请先填写正确的邮箱', 'Enter a valid email')); return; }
        sendCodeBtn.disabled = true;
        try {
          await api('/api/auth/registration-code', { method: 'POST', body: { email: em } });
          toast(t('验证码已发至邮箱，10分钟内有效', 'Verification code sent!'));
          let sec = 60;
          const timer = setInterval(() => {
            sec--;
            sendCodeBtn.textContent = sec > 0 ? `${sec}s` : t('获取验证码', 'Send Code');
            if (sec <= 0) { clearInterval(timer); sendCodeBtn.disabled = false; }
          }, 1000);
        } catch (e) {
          toast(e);
          sendCodeBtn.disabled = false;
        }
      }
    }, t('获取验证码', 'Send Code'));

    const submitBtn = el('button', {
      className: 'btn primary', style: { width: '100%', marginTop: '14px' },
      onClick: async () => {
        const account = emailInp.value.trim();
        const password = passInp.value;
        if (!account || !password) { toast(t('请填写账号与密码', 'Enter account and password')); return; }
        submitBtn.disabled = true;
        try {
          if (!loginMode) {
            const username = userInp.value.trim() || `家肴_${Math.random().toString(36).slice(2, 7)}`;
            await api('/api/auth/register', {
              method: 'POST',
              body: { email: account, password, username, code: codeInp.value.trim() }
            });
            toast(t('注册成功，正在自动登录…', 'Registered! Signing in…'));
            loginMode = true;
          }
          const res = await api('/api/auth/login', { method: 'POST', body: { account, password } });
          saveSession(res.token, res.user);
          toast(t(`欢迎回来，${res.user?.username || ''}！`, `Welcome, ${res.user?.username || ''}!`));
          if (onSessionChanged) onSessionChanged();
        } catch (e) {
          toast(e);
        } finally {
          submitBtn.disabled = false;
        }
      }
    }, loginMode ? t('登录', 'Sign In') : t('验证并注册', 'Register'));

    card.replaceChildren(
      el('div', { className: 'row-between', style: { marginBottom: '12px' } },
        el('strong', { style: { fontSize: '21px' } }, loginMode ? t('登录家肴', 'Sign In') : t('注册新账号', 'Create Account')),
        el('div', { className: 'seg-switch', style: { height: '30px' } },
          el('button', { className: state.lang === 'zh' ? 'active' : '', onClick: () => { setLanguage('zh'); draw(); } }, '中文'),
          el('button', { className: state.lang === 'en' ? 'active' : '', onClick: () => { setLanguage('en'); draw(); } }, 'EN')
        )
      ),
      saved.length ? el('div', { className: 'h-strip', style: { padding: '0 0 10px' } },
        saved.map(acc => el('button', {
          className: 'capsule',
          onClick: () => {
            if (acc.token && switchToSavedAccount(acc)) {
              toast(t(`已切换至 ${acc.username || acc.email}`, `Switched to ${acc.username || acc.email}`));
              if (onSessionChanged) onSessionChanged();
            } else {
              emailInp.value = acc.email || acc.username;
              passInp.focus();
            }
          }
        }, `👤 ${acc.email || acc.username}`))
      ) : null,
      el('label', { className: 'field-label', style: { marginTop: '0' } }, loginMode ? t('邮箱或用户名', 'Email or Username') : t('邮箱 *', 'Email *')),
      emailInp,
      !loginMode ? el('div', {},
        el('label', { className: 'field-label' }, t('昵称', 'Nickname')),
        userInp,
        el('label', { className: 'field-label' }, t('邮箱验证码 *', 'Verification Code *')),
        el('div', { className: 'row-center' }, codeInp, sendCodeBtn)
      ) : null,
      el('label', { className: 'field-label' }, t('密码 *', 'Password *')),
      passInp,
      submitBtn,
      el('div', { className: 'row-between', style: { marginTop: '12px', fontSize: '13.5px' } },
        el('button', {
          style: { border: '0', background: 'transparent', color: 'var(--primary-dark)', fontWeight: '700', padding: '4px 0' },
          onClick: () => { loginMode = !loginMode; draw(); }
        }, loginMode ? t('没有账号？立即注册', 'New here? Create account') : t('已有账号？去登录', 'Have an account? Sign in')),
        el('a', { href: '/reset-password.html', style: { color: 'var(--muted)', textDecoration: 'none' } }, t('忘记密码？', 'Forgot password?'))
      ),
      el('div', { style: { textAlign: 'center', marginTop: '14px', paddingTop: '10px', borderTop: '1px solid var(--outline-soft)' } },
        el('button', {
          style: { border: '0', background: 'transparent', color: 'var(--muted)', fontSize: '12.5px' },
          onClick: () => openFeedbackPage()
        }, t('遇到登录或使用问题？提交反馈 ›', 'Trouble signing in or found a bug? Send feedback ›'))
      )
    );
  };
  draw();
}

function openAccountSwitchPage(onSessionChanged) {
  openOverlay(t('切换账号', 'Switch Account'), (body, close) => {
    const draw = () => {
      const saved = getSavedAccounts();
      body.replaceChildren(
        el('div', { className: 'section-title' }, t('本机登录过的账号（60天免重复输密码）', 'Accounts on this device')),
        ...saved.map(acc => {
          const isCur = Number(acc.userId) === state.userId && isLoggedIn();
          return el('div', {
            className: 'paper-card',
            style: { display: 'flex', justifyContent: 'space-between', alignItems: 'center', cursor: 'pointer' },
            onClick: () => {
              if (isCur) { close(); return; }
              if (acc.token && switchToSavedAccount(acc)) {
                toast(t(`已切换至 ${acc.username || acc.email}`, `Switched to ${acc.username || acc.email}`));
                close();
                if (onSessionChanged) onSessionChanged();
              } else {
                clearSession(true);
                close();
                if (onSessionChanged) onSessionChanged();
              }
            }
          },
            el('div', {},
              el('strong', {}, acc.username || acc.email),
              el('div', { className: 'muted', style: { fontSize: '12px' } }, acc.email || '')
            ),
            el('div', { className: 'row-center' },
              el('span', { className: 'reason-badge' }, isCur ? t('当前使用', 'Current') : (acc.token ? t('一键切换', '1-tap switch') : t('需输密码', 'Re-login'))),
              !isCur ? el('button', {
                className: 'btn sm',
                onClick: e => { e.stopPropagation(); removeSavedAccount(acc.userId, acc.email); draw(); }
              }, '✕') : null
            )
          );
        }),
        el('div', { style: { padding: '8px 12px' } },
          el('button', {
            className: 'btn tonal', style: { width: '100%' },
            onClick: () => {
              // 保留旧账号有效 token，切到登录表单添加新账号
              state.token = '';
              state.userId = 0;
              close();
              if (onSessionChanged) onSessionChanged();
            }
          }, t('＋ 登录或注册其他账号', '＋ Sign in with another account'))
        )
      );
    };
    draw();
  });
}

export function openPreferencesPage() {
  openOverlay(t('口味偏好与忌口', 'Taste Preferences'), async (body) => {
    const reload = async () => {
      try {
        const rows = (await api('/api/preferences')) || [];
        const addPref = async kind => {
          const nm = prompt(kind === 'LIKE' ? t('输入爱吃的食材或口味：', 'Liked ingredient/flavor:') : t('输入忌口/不吃的食材（推荐菜谱时将自动降权）：', 'Disliked/avoided ingredient:'));
          if (!nm || !nm.trim()) return;
          await api('/api/preferences', { method: 'POST', body: { kind, ingredient_name: nm.trim(), note: '' } });
          reload();
        };
        const renderGroup = (kind, title) => {
          const items = rows.filter(r => r.kind === kind);
          return el('div', { className: 'paper-card' },
            el('div', { className: 'row-between', style: { marginBottom: '8px' } },
              el('strong', { style: { fontSize: '16px' } }, title),
              el('button', { className: 'btn sm tonal', onClick: () => addPref(kind) }, '＋ ' + t('添加', 'Add'))
            ),
            items.length ? items.map(p => el('div', { className: 'row-between', style: { padding: '6px 0', borderTop: '1px dashed var(--outline-soft)' } },
              el('span', {}, p.ingredient_name || p.note),
              el('button', { className: 'btn sm', onClick: async () => { await api(`/api/preferences/${p.id}`, { method: 'DELETE' }); reload(); } }, '✕')
            )) : el('div', { className: 'muted', style: { fontSize: '13px' } }, t('暂无记录', 'None yet'))
          );
        };
        body.replaceChildren(
          renderGroup('LIKE', '❤️ ' + t('爱吃的食材与口味', 'Favorite Ingredients')),
          renderGroup('AVOID', '🚫 ' + t('忌口与不吃（智能推荐自动避雷）', 'Avoid / Dislikes'))
        );
      } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
    };
    await reload();
  });
}

export function openAiUsagePage() {
  openOverlay(t('AI 用量统计', 'AI Usage'), async (body) => {
    try {
      const d = await api('/api/ai/usage/my');
      body.replaceChildren(
        el('div', { className: 'paper-card', style: { background: 'var(--pale)' } },
          el('strong', { style: { color: 'var(--primary-dark)', display: 'block', marginBottom: '4px' } }, t('今日免费 AI 额度', 'Today’s Free AI Quota')),
          el('div', { style: { fontSize: '14px' } },
            t(
              `今日已用 ${d.today_calls || 0} / ${d.daily_call_limit || 8} 次（含拍图 ${d.today_vision_calls || 0} / ${d.daily_vision_limit || 3} 次） · ${(d.today_tokens || 0).toLocaleString()} / ${(d.daily_token_limit || 50000).toLocaleString()} Tokens`,
              `Used today: ${d.today_calls || 0} / ${d.daily_call_limit || 8} calls (photo scans ${d.today_vision_calls || 0} / ${d.daily_vision_limit || 3})`
            )
          )
        ),
        el('div', { className: 'paper-card' },
          el('div', { className: 'row-between' },
            el('div', {}, el('div', { className: 'muted', style: { fontSize: '12px' } }, t('本月累计 Tokens', 'This Month')), el('strong', { style: { fontSize: '18px' } }, String(d.month_tokens || 0))),
            el('div', {}, el('div', { className: 'muted', style: { fontSize: '12px' } }, t('总调用次数', 'Total Calls')), el('strong', { style: { fontSize: '18px' } }, String(d.total_calls || 0)))
          )
        ),
        el('div', { className: 'muted', style: { fontSize: '12px', padding: '6px 16px', lineHeight: '1.6' } },
          t(
            `说明：云端 AI 辅助功能（小票/食材识图、AI 菜谱文字整理）设有每日免费额度硬上限（默认每日最多 ${d.daily_call_limit || 8} 次调用或 ${(d.daily_token_limit || 50000).toLocaleString()} Tokens，其中拍图识别最多 ${d.daily_vision_limit || 3} 次，次日 00:00 自动重置）；超出后仍可正常手动录入。`,
            `Note: Cloud AI helpers include a daily free hard cap (up to ${d.daily_call_limit || 8} calls or ${(d.daily_token_limit || 50000).toLocaleString()} tokens/day, resetting at 00:00). Manual entry is always unlimited.`
          )
        )
      );
    } catch (e) { body.replaceChildren(el('div', { className: 'empty-box' }, e.message)); }
  });
}

export function openFeedbackPage() {
  let category = 'bug';
  const shots = [];
  openOverlay(t('问题反馈与建议', 'Feedback & Bug Report'), async (body) => {
    const catRow = el('div', { className: 'row-center', style: { marginBottom: '10px' } });
    const contentInp = el('textarea', { className: 'field-textarea', style: { minHeight: '120px' }, placeholder: t('请描述遇到的问题或建议，我们会尽快排查并在此页面回复您…', 'Describe the issue or idea…') });
    const contactInp = el('input', { className: 'field-input', value: state.userEmail || '', placeholder: t('联系方式（选填）', 'Email or contact (optional)') });
    const shotInfo = el('span', { className: 'muted', style: { fontSize: '12px' } });
    const historyBox = el('div');

    const drawCats = () => {
      catRow.replaceChildren(...[
        ['bug', t('🐛 Bug 故障', '🐛 Bug')],
        ['suggestion', t('💡 功能建议', '💡 Idea')],
        ['other', t('💬 其他', '💬 Other')],
      ].map(([k, lbl]) => el('button', {
        className: 'capsule' + (category === k ? ' solid' : ''),
        style: { flex: '1' },
        onClick: () => { category = k; drawCats(); }
      }, lbl)));
    };
    drawCats();

    const loadHistory = async () => {
      if (!isLoggedIn()) return;
      try {
        const rows = (await api('/api/feedback/my', { silent401: true })) || [];
        if (!rows.length) return;
        historyBox.replaceChildren(
          el('div', { className: 'section-title' }, t('我的反馈记录', 'My Submissions')),
          ...rows.map(item => el('div', { className: 'paper-card' },
            el('div', { className: 'row-between', style: { fontSize: '12px', color: 'var(--muted)' } },
              el('span', {}, (item.created_at || '').slice(0, 16).replace('T', ' ')),
              el('span', { className: 'reason-badge' }, item.status === 'resolved' ? t('已处理 ✓', 'Resolved ✓') : t('待处理', 'In review'))
            ),
            el('div', { style: { marginTop: '6px', whiteSpace: 'pre-wrap' } }, item.content),
            item.admin_reply ? el('div', { style: { marginTop: '8px', padding: '8px 10px', borderRadius: '10px', background: 'var(--pale)', color: 'var(--primary-dark)', fontSize: '13px', fontWeight: '700' } },
              `${t('开发者回复：', 'Reply: ')}${item.admin_reply}`) : null
          ))
        );
      } catch {}
    };

    body.append(
      el('div', { className: 'paper-card' },
        catRow,
        contentInp,
        isLoggedIn() ? el('div', { className: 'row-center', style: { marginTop: '8px' } },
          el('button', {
            className: 'btn sm',
            onClick: async () => {
              if (shots.length >= 3) return;
              const f = await pickImageFile({ camera: false });
              if (!f) return;
              try { shots.push(await uploadPhotoFile(f, 'other')); shotInfo.textContent = t(`已附 ${shots.length} 张截图`, `${shots.length} screenshot(s)`); } catch (e) { toast(e); }
            }
          }, t('＋ 添加截图', '＋ Add Screenshot')),
          shotInfo
        ) : null,
        el('label', { className: 'field-label' }, t('联系方式（选填）', 'Contact (optional)')),
        contactInp,
        el('button', {
          className: 'btn primary', style: { width: '100%', marginTop: '12px' },
          onClick: async () => {
            if (contentInp.value.trim().length < 4) { toast(t('请至少输入 4 个字的问题描述', 'Please enter at least 4 characters')); return; }
            try {
              await api('/api/feedback', {
                method: 'POST',
                body: {
                  category,
                  content: contentInp.value.trim(),
                  images: shots,
                  contact: contactInp.value.trim(),
                  app_version: 'PWA-1.3.0',
                  device_info: navigator.userAgent.slice(0, 150),
                }
              });
              toast(t('感谢反馈！我们已收到您的报告', 'Thank you! Feedback submitted'));
              contentInp.value = '';
              shots.length = 0;
              shotInfo.textContent = '';
              loadHistory();
            } catch (e) { toast(e); }
          }
        }, t('提交反馈', 'Submit'))
      ),
      historyBox
    );
    loadHistory();
  });
}
