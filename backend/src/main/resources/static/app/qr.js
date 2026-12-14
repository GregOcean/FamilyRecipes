// 纯前端零依赖 ISO/IEC 18004 QR Code (Version 3-L, 29x29, 最多53字节) SVG 生成器
// 专用于生成与 Android ZXing 完全互通的用户名片码：familyrecipes://add_friend?userId=<id>

const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
})();

function gfMul(a, b) {
  return (a === 0 || b === 0) ? 0 : GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(ecLen) {
  let poly = [1];
  for (let i = 0; i < ecLen; i++) {
    const next = new Array(poly.length + 1).fill(0);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

function rsRemainder(data, ecLen) {
  const gen = rsGeneratorPoly(ecLen);
  const res = new Uint8Array(ecLen);
  for (const byte of data) {
    const factor = byte ^ res[0];
    res.copyWithin(0, 1);
    res[ecLen - 1] = 0;
    for (let i = 0; i < ecLen; i++) {
      res[i] ^= gfMul(gen[i + 1], factor);
    }
  }
  return res;
}

// Version 3-L: size=29, dataCodewords=55, ecCodewords=15, alignment=[6, 22]
export function renderQrSvg(text, pixelSize = 220) {
  const bytes = new TextEncoder().encode(text);
  const totalData = 55;
  const ecLen = 15;
  if (bytes.length > 53) throw new Error('QR payload exceeds V3-L capacity');

  const bits = [];
  const pushBits = (val, len) => {
    for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
  };
  pushBits(0b0100, 4); // Byte mode
  pushBits(bytes.length, 8);
  for (const b of bytes) pushBits(b, 8);
  pushBits(0, Math.min(4, totalData * 8 - bits.length));
  while (bits.length % 8 !== 0) bits.push(0);

  const dataCw = new Uint8Array(totalData);
  for (let i = 0; i < bits.length / 8; i++) {
    let v = 0;
    for (let b = 0; b < 8; b++) v = (v << 1) | bits[i * 8 + b];
    dataCw[i] = v;
  }
  const pads = [0xec, 0x11];
  for (let i = bits.length / 8, p = 0; i < totalData; i++, p ^= 1) {
    dataCw[i] = pads[p];
  }

  const ecCw = rsRemainder(dataCw, ecLen);
  const allCw = new Uint8Array(totalData + ecLen);
  allCw.set(dataCw, 0);
  allCw.set(ecCw, totalData);

  const size = 29;
  const grid = Array.from({ length: size }, () => new Uint8Array(size));
  const reserved = Array.from({ length: size }, () => new Uint8Array(size));

  const setModule = (r, c, dark) => {
    if (r < 0 || r >= size || c < 0 || c >= size) return;
    grid[r][c] = dark ? 1 : 0;
    reserved[r][c] = 1;
  };

  const placeFinder = (top, left) => {
    for (let dr = -1; dr <= 7; dr++) {
      for (let dc = -1; dc <= 7; dc++) {
        const inOuter = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
        const onBorder = dr === 0 || dr === 6 || dc === 0 || dc === 6;
        const inCore = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
        setModule(top + dr, left + dc, inOuter && (onBorder || inCore));
      }
    }
  };
  placeFinder(0, 0);
  placeFinder(0, size - 7);
  placeFinder(size - 7, 0);

  // Alignment pattern at (22, 22)
  for (let dr = -2; dr <= 2; dr++) {
    for (let dc = -2; dc <= 2; dc++) {
      const dark = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
      setModule(22 + dr, 22 + dc, dark);
    }
  }

  // Timing patterns
  for (let i = 8; i < size - 8; i++) {
    if (!reserved[6][i]) setModule(6, i, i % 2 === 0);
    if (!reserved[i][6]) setModule(i, 6, i % 2 === 0);
  }
  // Dark module
  setModule(4 * 3 + 9, 8, true);

  // Reserve format info slots
  for (let i = 0; i < 9; i++) {
    if (!reserved[8][i]) reserved[8][i] = 1;
    if (!reserved[i][8]) reserved[i][8] = 1;
  }
  for (let i = 0; i < 8; i++) {
    reserved[8][size - 1 - i] = 1;
    reserved[size - 1 - i][8] = 1;
  }

  // Zig-zag data bits placement
  const stream = [];
  for (const cw of allCw) {
    for (let b = 7; b >= 0; b--) stream.push((cw >>> b) & 1);
  }
  let bitIdx = 0;
  let upward = true;
  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let vert = 0; vert < size; vert++) {
      const r = upward ? size - 1 - vert : vert;
      for (let j = 0; j < 2; j++) {
        const c = right - j;
        if (!reserved[r][c]) {
          const bit = bitIdx < stream.length ? stream[bitIdx++] : 0;
          // Mask 0: (r + c) % 2 === 0
          grid[r][c] = ((r + c) % 2 === 0) ? (bit ^ 1) : bit;
        }
      }
    }
    upward = !upward;
  }

  // Format bits for EC Level L (01) + Mask 0 (000) => precomputed 15-bit BCH ^ 0x5412 = 0x77c4
  const formatBits = 0x77c4;
  const fBit = i => (formatBits >>> i) & 1;
  const posA = [[8,0],[8,1],[8,2],[8,3],[8,4],[8,5],[8,7],[8,8],[7,8],[5,8],[4,8],[3,8],[2,8],[1,8],[0,8]];
  for (let i = 0; i < 15; i++) {
    const [r, c] = posA[i];
    grid[r][c] = fBit(14 - i);
  }
  for (let i = 0; i < 7; i++) grid[size - 1 - i][8] = fBit(14 - i);
  for (let i = 7; i < 15; i++) grid[8][size - 15 + i] = fBit(14 - i);

  const margin = 2;
  const view = size + margin * 2;
  let path = '';
  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) {
      if (grid[r][c]) path += `M${c + margin},${r + margin}h1v1h-1z`;
    }
  }
  const wrapper = document.createElement('div');
  wrapper.innerHTML = `<svg xmlns="http://www.w3.org/2000/svg" width="${pixelSize}" height="${pixelSize}" viewBox="0 0 ${view} ${view}" shape-rendering="crispEdges" style="border-radius:14px;border:1px solid #E5D6C7;background:#fff;display:block;margin:0 auto"><rect width="100%" height="100%" fill="#ffffff"/><path d="${path}" fill="#302820"/></svg>`;
  return wrapper.firstElementChild;
}

export function parseFriendQrPayload(raw) {
  if (!raw) return null;
  const m = String(raw).trim().match(/^familyrecipes:\/\/add_friend\?userId=([1-9][0-9]*)$/);
  return m ? Number(m[1]) : null;
}
