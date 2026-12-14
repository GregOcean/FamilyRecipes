// 核心状态、60天自动续期网络层、多账号秒切、iPhone 照片压缩与双语工具

const STORAGE_SESSION = 'fr_pwa_session_v1';
const STORAGE_ACCOUNTS = 'fr_pwa_accounts_v1';
const STORAGE_KITCHEN = 'fr_pwa_kitchen_v1';
const STORAGE_LANG = 'family-recipes-language';

export const state = {
  lang: localStorage.getItem(STORAGE_LANG) === 'en' ? 'en' : 'zh',
  token: '',
  userId: 0,
  userEmail: '',
  userName: '',
  userAvatar: '',
  kitchenId: null,
  kitchenName: '',
  groupId: null,
  kitchens: [],
  activeTab: 'recipes', // recipes | stock | meals | messages | profile
  mealTab: 'fridge',    // fridge | list
  stockMode: 'stock',   // stock | staples
  stockStorageFilter: '',
  recipeQuery: '',
  stockQuery: '',
  messageQuery: '',
  unreadTotal: 0,
};

export function t(zh, en) {
  return state.lang === 'en' ? en : zh;
}

export function setLanguage(nextLang) {
  state.lang = nextLang === 'en' ? 'en' : 'zh';
  localStorage.setItem(STORAGE_LANG, state.lang);
  document.documentElement.lang = state.lang === 'en' ? 'en' : 'zh-CN';
}

function syncScopedAuthCookies(token) {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  if (token) {
    const maxAge = 60 * 24 * 3600;
    document.cookie = `fr_media_token=${token}; Path=/api/upload/files; Max-Age=${maxAge}; SameSite=Strict${secure}`;
    document.cookie = `fr_ws_token=${token}; Path=/ws/chat; Max-Age=${maxAge}; SameSite=Strict${secure}`;
  } else {
    document.cookie = `fr_media_token=; Path=/api/upload/files; Max-Age=0; SameSite=Strict${secure}`;
    document.cookie = `fr_ws_token=; Path=/ws/chat; Max-Age=0; SameSite=Strict${secure}`;
  }
}

export function loadSession() {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_SESSION) || 'null');
    if (raw && raw.token && raw.userId) {
      state.token = raw.token;
      state.userId = Number(raw.userId);
      state.userEmail = raw.userEmail || '';
      state.userName = raw.userName || '';
      state.userAvatar = raw.userAvatar || '';
    }
  } catch {}
  try {
    const k = JSON.parse(localStorage.getItem(STORAGE_KITCHEN) || 'null');
    if (k && k.userId === state.userId && k.kitchenId) {
      state.kitchenId = Number(k.kitchenId);
      state.kitchenName = k.kitchenName || '';
      state.groupId = k.groupId ? Number(k.groupId) : null;
    }
  } catch {}
  syncScopedAuthCookies(state.token);
  document.documentElement.lang = state.lang === 'en' ? 'en' : 'zh-CN';
}

export function isLoggedIn() {
  return Boolean(state.token && state.userId > 0);
}

export function saveSession(token, user) {
  state.token = token || '';
  state.userId = Number(user?.id || 0);
  state.userEmail = user?.email || '';
  state.userName = user?.username || '';
  state.userAvatar = user?.avatar || '';
  localStorage.setItem(STORAGE_SESSION, JSON.stringify({
    token: state.token,
    userId: state.userId,
    userEmail: state.userEmail,
    userName: state.userName,
    userAvatar: state.userAvatar,
  }));
  syncScopedAuthCookies(state.token);
  rememberSavedAccount({
    userId: state.userId,
    email: state.userEmail,
    username: state.userName,
    avatar: state.userAvatar,
    token: state.token,
  });
}

export function updateRenewedToken(newToken) {
  if (!newToken || newToken === state.token) return;
  state.token = newToken;
  saveSession(newToken, {
    id: state.userId,
    email: state.userEmail,
    username: state.userName,
    avatar: state.userAvatar,
  });
}

export function clearSession(keepSavedToken = false) {
  const prevId = state.userId;
  if (!keepSavedToken && prevId > 0) {
    const list = getSavedAccounts().map(a => a.userId === prevId ? { ...a, token: '' } : a);
    localStorage.setItem(STORAGE_ACCOUNTS, JSON.stringify(list));
  }
  state.token = '';
  state.userId = 0;
  state.userEmail = '';
  state.userName = '';
  state.userAvatar = '';
  state.kitchenId = null;
  state.kitchenName = '';
  state.groupId = null;
  state.kitchens = [];
  localStorage.removeItem(STORAGE_SESSION);
  localStorage.removeItem(STORAGE_KITCHEN);
  syncScopedAuthCookies('');
}

export function saveCurrentKitchen(k) {
  if (!k) return;
  state.kitchenId = Number(k.id);
  state.kitchenName = k.name || '';
  state.groupId = k.group_id ? Number(k.group_id) : (k.groupId ? Number(k.groupId) : null);
  localStorage.setItem(STORAGE_KITCHEN, JSON.stringify({
    userId: state.userId,
    kitchenId: state.kitchenId,
    kitchenName: state.kitchenName,
    groupId: state.groupId,
  }));
}

export function getSavedAccounts() {
  try {
    const arr = JSON.parse(localStorage.getItem(STORAGE_ACCOUNTS) || '[]');
    return Array.isArray(arr) ? arr : [];
  } catch {
    return [];
  }
}

export function rememberSavedAccount(acc) {
  if (!acc || (!acc.email && !acc.username)) return;
  const list = getSavedAccounts().filter(
    x => !(x.userId && acc.userId && Number(x.userId) === Number(acc.userId)) &&
         !(x.email && acc.email && x.email.toLowerCase() === acc.email.toLowerCase())
  );
  list.unshift({
    userId: Number(acc.userId || 0),
    email: acc.email || '',
    username: acc.username || '',
    avatar: acc.avatar || '',
    token: acc.token || '',
    updatedAt: Date.now(),
  });
  localStorage.setItem(STORAGE_ACCOUNTS, JSON.stringify(list.slice(0, 8)));
}

export function removeSavedAccount(userId, email) {
  const list = getSavedAccounts().filter(
    x => !(userId && Number(x.userId) === Number(userId)) &&
         !(email && x.email.toLowerCase() === email.toLowerCase())
  );
  localStorage.setItem(STORAGE_ACCOUNTS, JSON.stringify(list));
}

export function switchToSavedAccount(acc) {
  if (!acc || !acc.token || !acc.userId) return false;
  state.kitchenId = null;
  state.kitchenName = '';
  state.groupId = null;
  state.kitchens = [];
  saveSession(acc.token, {
    id: acc.userId,
    email: acc.email,
    username: acc.username,
    avatar: acc.avatar,
  });
  return true;
}

export function mediaUrl(raw) {
  if (!raw) return '';
  const idx = raw.indexOf('/api/upload/files/');
  if (idx >= 0) return raw.slice(idx);
  return raw;
}

export function localizeServerMsg(msg) {
  if (!msg) return t('请求失败，请稍后重试', 'Request failed, please try again');
  if (msg.includes(' / ')) {
    const [zhPart, enPart] = msg.split(' / ');
    return (state.lang === 'en' ? enPart : zhPart).trim() || msg;
  }
  return msg;
}

export function toast(msg, duration = 2600) {
  const host = document.getElementById('toastHost');
  if (!host) return;
  const el = document.createElement('div');
  el.className = 'toast-msg';
  el.textContent = typeof msg === 'string' ? localizeServerMsg(msg) : localizeServerMsg(msg?.message || '');
  host.appendChild(el);
  setTimeout(() => el.remove(), duration);
}

let onUnauthorizedCallback = null;
export function setOnUnauthorized(fn) {
  onUnauthorizedCallback = fn;
}

export async function api(path, options = {}) {
  const { method = 'GET', body, formData, headers = {}, silent401 = false } = options;
  const reqHeaders = {
    'Accept-Language': state.lang === 'en' ? 'en' : 'zh-CN',
    ...headers,
  };
  if (state.token) {
    reqHeaders['Authorization'] = 'Bearer ' + state.token;
  }
  let fetchBody;
  if (formData) {
    fetchBody = formData;
  } else if (body !== undefined) {
    reqHeaders['Content-Type'] = 'application/json';
    fetchBody = JSON.stringify(body);
  }
  const url = path.startsWith('/api/') || path.startsWith('http') ? path : '/api/' + path.replace(/^\/+/, '');
  const res = await fetch(url, {
    method: formData ? (options.method || 'POST') : (body !== undefined && method === 'GET' ? 'POST' : method),
    headers: reqHeaders,
    body: fetchBody,
  });

  const renewed = res.headers.get('X-Renewed-Token');
  if (renewed) updateRenewedToken(renewed);

  let json = null;
  try {
    json = await res.json();
  } catch {}

  if (res.status === 401) {
    if (!silent401 && isLoggedIn()) {
      clearSession(false);
      toast(t('登录已过期，请重新登录', 'Session expired, please sign in again'));
      if (onUnauthorizedCallback) onUnauthorizedCallback();
    }
    throw new Error(localizeServerMsg(json?.message || t('请先登录', 'Please sign in first')));
  }

  if (!res.ok || (json && json.code && json.code !== 200)) {
    throw new Error(localizeServerMsg(json?.message || `HTTP ${res.status}`));
  }
  return json ? json.data : null;
}

/**
 * iPhone 相机 HEIC / 48MP 高清照片前端压缩转码：
 * 统一压缩至最长边 <= maxEdge 的标准 JPEG Blob，完美兼容服务端 Java ImageIO 并把上传体积降到 ~300KB。
 */
export async function compressImage(file, maxEdge = 1800, quality = 0.85) {
  if (!file) throw new Error(t('未选择图片', 'No image selected'));
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error(t('读取图片失败', 'Failed to read image')));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error(t('暂不支持该图片格式，请截图后上传', 'Unsupported image format')));
      img.onload = () => {
        let w = img.naturalWidth || img.width;
        let h = img.naturalHeight || img.height;
        if (w > maxEdge || h > maxEdge) {
          const ratio = Math.min(maxEdge / w, maxEdge / h);
          w = Math.max(1, Math.round(w * ratio));
          h = Math.max(1, Math.round(h * ratio));
        }
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, w, h);
        ctx.drawImage(img, 0, 0, w, h);
        canvas.toBlob(blob => {
          if (!blob) {
            reject(new Error(t('图片编码失败', 'Failed to encode image')));
            return;
          }
          resolve(new File([blob], (file.name || 'photo').replace(/\.[^.]+$/, '') + '.jpg', { type: 'image/jpeg' }));
        }, 'image/jpeg', quality);
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  });
}

export async function uploadPhotoFile(file, category = 'other', maxEdge = 1800, quality = 0.85) {
  const jpg = await compressImage(file, maxEdge, quality);
  const fd = new FormData();
  fd.append('file', jpg, jpg.name);
  return api(`/api/upload/image?category=${encodeURIComponent(category)}`, { method: 'POST', formData: fd });
}

export function pickImageFile({ camera = false } = {}) {
  return new Promise(resolve => {
    const input = document.getElementById(camera ? 'hiddenCameraInput' : 'hiddenGalleryInput');
    input.value = '';
    input.onchange = () => {
      const f = input.files && input.files[0] ? input.files[0] : null;
      resolve(f);
    };
    input.click();
  });
}

export function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'className') node.className = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(node.style, v);
    else if (k.startsWith('on') && typeof v === 'function') node.addEventListener(k.slice(2).toLowerCase(), v);
    else if (v === true) node.setAttribute(k, '');
    else node.setAttribute(k, String(v));
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.appendChild(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

export function openSheet(builder) {
  const root = document.getElementById('sheetRoot');
  root.replaceChildren();
  const panel = el('div', { className: 'sheet-panel', onClick: e => e.stopPropagation() });
  const close = () => {
    root.hidden = true;
    root.replaceChildren();
  };
  root.onclick = close;
  builder(panel, close);
  root.appendChild(panel);
  root.hidden = false;
  return close;
}

export function openOverlay(titleText, builder, trailingNode = null) {
  const root = document.getElementById('overlayRoot');
  root.replaceChildren();
  const close = () => {
    root.hidden = true;
    root.replaceChildren();
  };
  const head = el('div', { className: 'overlay-header' },
    el('button', { className: 'btn sm', onClick: close }, '‹ ' + t('返回', 'Back')),
    el('strong', { style: { flex: '1', fontSize: '18px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' } }, titleText),
    trailingNode
  );
  const body = el('div', { className: 'overlay-body' });
  root.append(head, body);
  root.hidden = false;
  builder(body, close, head);
  return close;
}

export function showFullPhoto(url) {
  const src = mediaUrl(url);
  if (!src) return;
  const modal = el('div', {
    style: {
      position: 'fixed', inset: '0', zIndex: '110', background: 'rgba(0,0,0,0.92)',
      display: 'grid', placeItems: 'center', padding: '20px'
    },
    onClick: () => modal.remove()
  },
    el('img', { src, style: { maxWidth: '100%', maxHeight: '90dvh', objectFit: 'contain', borderRadius: '10px' } }),
    el('button', {
      style: {
        position: 'absolute', top: 'calc(16px + env(safe-area-inset-top,0px))', right: '16px',
        width: '36px', height: '36px', borderRadius: '18px', border: '0', background: 'rgba(255,255,255,0.2)',
        color: '#fff', fontSize: '18px'
      },
      onClick: () => modal.remove()
    }, '✕')
  );
  document.body.appendChild(modal);
}
