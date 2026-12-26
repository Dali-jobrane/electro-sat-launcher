'use strict';
// Finds an app's name, version, description and icon behind its download link. The icon becomes a small PNG.
// The server only passes on the bytes asked for (server/worker.js, "peek"); an APK is read here, piece by
// piece, so that a file of 100 MB costs the phone a few hundred kilobytes.
const AppIcon = (() => {
  const SIZE = 192, MAX_PART = 12 * 1024 * 1024;
  const ATTR = {label: 0x01010001, versionName: 0x0101021c, name: 0x01010003, icon: 0x01010002, roundIcon: 0x0101052c, banner: 0x010103f2, drawable: 0x01010199, src: 0x01010119, color: 0x010101a5, startColor: 0x0101019d,
    pathData: 0x01010405, fillColor: 0x01010404, strokeColor: 0x01010406, strokeWidth: 0x01010407, viewportWidth: 0x01010402, viewportHeight: 0x01010403,
    rotation: 0x01010326, scaleX: 0x01010324, scaleY: 0x01010325, pivotX: 0x010101b5, pivotY: 0x010101b6, translateX: 0x0101045a, translateY: 0x0101045b};
  const view = bytes => new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const fail = why => { throw new Error('icon: ' + why); };

  /* ---------- the APK, which is a ZIP file ---------- */
  // "source" is {size, read(from, to)}, over the network or over a file of this device.
  async function openZip(source) {
    const from = Math.max(0, source.size - 65557), tail = await source.read(from, source.size), t = view(tail);
    let end = tail.length - 22;
    while (end >= 0 && t.getUint32(end, true) !== 0x06054b50) end--;
    if (end < 0) fail('not a zip');
    const length = t.getUint32(end + 12, true), start = t.getUint32(end + 16, true);
    if (length > MAX_PART) fail('too many files');
    const list = start >= from ? tail.subarray(start - from, start - from + length) : await source.read(start, start + length), d = view(list);
    const files = new Map(), text = new TextDecoder();
    for (let at = 0; at + 46 <= list.length && d.getUint32(at, true) === 0x02014b50;) {
      const name = d.getUint16(at + 28, true), more = d.getUint16(at + 30, true) + d.getUint16(at + 32, true);
      files.set(text.decode(list.subarray(at + 46, at + 46 + name)), {method: d.getUint16(at + 10, true), packed: d.getUint32(at + 20, true), at: d.getUint32(at + 42, true)});
      at += 46 + name + more;
    }
    return {
      has: name => files.has(name),
      async file(name) {
        const entry = files.get(name) || fail('no ' + name);
        if (entry.packed > MAX_PART) fail(name + ' is too large');
        // The local header repeats the name and may be padded, so a little more is asked for at once.
        let part = await source.read(entry.at, Math.min(source.size, entry.at + 30 + name.length * 3 + 4200 + entry.packed));
        const h = view(part), skip = 30 + h.getUint16(26, true) + h.getUint16(28, true);
        if (part.length < skip + entry.packed) part = await source.read(entry.at, entry.at + skip + entry.packed);
        const data = part.slice(skip, skip + entry.packed);
        if (entry.method === 0) return data;
        return new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).arrayBuffer());
      }
    };
  }

  /* ---------- Android's binary XML and resource table ---------- */
  function strings(bytes, at) {
    const d = view(bytes), count = d.getUint32(at + 8, true), utf8 = (d.getUint32(at + 16, true) & 256) !== 0, start = at + d.getUint32(at + 20, true), offsets = at + d.getUint16(at + 2, true);
    const text = new TextDecoder(utf8 ? 'utf-8' : 'utf-16le');
    return i => {
      if (i >= count) return '';
      let p = start + d.getUint32(offsets + i * 4, true);
      if (utf8) {
        p += bytes[p] & 128 ? 2 : 1;
        const length = bytes[p] & 128 ? (bytes[p] & 127) << 8 | bytes[p + 1] : bytes[p];
        p += bytes[p] & 128 ? 2 : 1;
        return text.decode(bytes.subarray(p, p + length));
      }
      let length = d.getUint16(p, true); p += 2;
      if (length & 0x8000) { length = (length & 0x7fff) << 16 | d.getUint16(p, true); p += 2; }
      return text.decode(bytes.subarray(p, p + length * 2));
    };
  }
  function readXml(bytes) {
    const d = view(bytes), root = {name: '', attrs: {}, children: []}, stack = [root];
    let text = () => '', ids = [];
    if (d.getUint16(0, true) !== 3) fail('not binary xml');
    for (let at = d.getUint16(2, true); at + 8 <= bytes.length;) {
      const type = d.getUint16(at, true), head = d.getUint16(at + 2, true), size = d.getUint32(at + 4, true);
      if (size < 8) break;
      if (type === 1) text = strings(bytes, at);
      else if (type === 0x180) ids = Array.from({length: (size - head) / 4}, (_, i) => d.getUint32(at + head + i * 4, true));
      else if (type === 0x102) {
        const node = {name: text(d.getUint32(at + head + 4, true)), attrs: {}, children: []}, first = at + head + d.getUint16(at + head + 8, true), each = d.getUint16(at + head + 10, true);
        for (let i = 0; i < d.getUint16(at + head + 12, true); i++) {
          const p = first + i * each, key = d.getUint32(p + 4, true), kind = bytes[p + 15], data = d.getUint32(p + 16, true);
          node.attrs[ids[key] || text(key)] = {kind, data, text: kind === 3 ? text(data) : ''};
        }
        stack[stack.length - 1].children.push(node); stack.push(node);
      } else if (type === 0x103) stack.pop();
      at += size;
    }
    return root.children[0] || fail('empty xml');
  }
  // Every value that a resource number has, one for each screen density.
  function readTable(bytes) {
    const d = view(bytes), packages = new Map();
    let text = () => '';
    for (let at = d.getUint16(2, true); at + 8 <= bytes.length;) {
      const type = d.getUint16(at, true), size = d.getUint32(at + 4, true);
      if (size < 8) break;
      if (type === 1) text = strings(bytes, at);
      if (type === 0x200) {
        const types = [];
        for (let p = at + d.getUint16(at + 2, true); p + 8 <= at + size;) {
          const length = d.getUint32(p + 4, true);
          if (length < 8) break;
          if (d.getUint16(p, true) === 0x201) types.push(p);
          p += length;
        }
        packages.set(d.getUint32(at + 8, true), types);
      }
      at += size;
    }
    return function values(id) {
      const found = [], index = id & 0xffff;
      for (const p of packages.get(id >>> 24) || []) {
        if (bytes[p + 8] !== (id >>> 16 & 255)) continue;
        const head = d.getUint16(p + 2, true), flags = bytes[p + 9], count = d.getUint32(p + 12, true), entries = p + d.getUint32(p + 16, true);
        let offset = -1;
        if (flags & 1) {
          for (let i = 0; i < count; i++) if (d.getUint16(p + head + i * 4, true) === index) offset = d.getUint16(p + head + i * 4 + 2, true) * 4;
        } else if (index < count) {
          offset = flags & 2 ? d.getUint16(p + head + index * 2, true) : d.getUint32(p + head + index * 4, true);
          if (offset === (flags & 2 ? 0xffff : 0xffffffff)) offset = -1; else if (flags & 2) offset *= 4;
        }
        if (offset < 0) continue;
        const e = entries + offset, how = d.getUint16(e + 2, true), density = d.getUint16(p + 20 + 14, true);
        if (how & 1) continue;
        const compact = how & 8, kind = compact ? how >> 8 : bytes[e + d.getUint16(e, true) + 3], data = d.getUint32(compact ? e + 4 : e + d.getUint16(e, true) + 4, true);
        found.push({density, local: d.getUint32(p + 20 + 8, true) !== 0, kind, data, text: kind === 3 ? text(data) : ''});
      }
      return found;
    };
  }

  /* ---------- from a drawable to something the page can draw ---------- */
  const isColor = kind => kind >= 0x1c && kind <= 0x1f;
  const css = argb => `rgba(${argb >>> 16 & 255},${argb >>> 8 & 255},${argb & 255},${(argb >>> 24) / 255})`;
  function pictureType(b) {
    if (b[0] === 0x89 && b[1] === 0x50) return 'image/png';
    if (b[0] === 0xff && b[1] === 0xd8) return 'image/jpeg';
    if (b[0] === 0x47 && b[1] === 0x49 && b[2] === 0x46) return 'image/gif';
    if (b[0] === 0x52 && b[1] === 0x49 && b[8] === 0x57 && b[9] === 0x45) return 'image/webp';
    if (b[0] === 0 && b[1] === 0 && b[2] === 1 && b[3] === 0) return 'image/x-icon';
    return /^\s*(<\?xml[^>]*>\s*)?(<!--[^]*?-->\s*)*(<!DOCTYPE svg[^>]*>\s*)?<svg[\s>]/i.test(new TextDecoder().decode(b.subarray(0, 2000))) ? 'image/svg+xml' : '';
  }
  function reader(zip, values) {
    const real = value => { const f = new DataView(new ArrayBuffer(4)); f.setUint32(0, value.data); return value.kind === 4 ? f.getFloat32(0) : value.data | 0; };
    // A color may be written as it is, as a reference, or as a list or a gradient in its own file.
    async function color(value, depth = 0) {
      if (!value || depth > 6) return null;
      if (isColor(value.kind)) return css(value.data);
      if (value.kind === 1 || value.kind === 7) { const [next] = values(value.data); return color(next, depth + 1); }
      if (value.kind !== 3 || !zip.has(value.text)) return null;
      const all = []; const walk = node => { all.push(node.attrs); node.children.forEach(walk); };
      walk(readXml(await zip.file(value.text)));
      const holder = all.find(a => a[ATTR.color] || a[ATTR.startColor]);
      return holder ? color(holder[ATTR.color] || holder[ATTR.startColor], depth + 1) : null;
    }
    async function vector(root) {
      const number = (node, key, other) => node.attrs[ATTR[key]] ? real(node.attrs[ATTR[key]]) : other;
      const draw = async node => {
        if (node.name === 'path') {
          let path = node.attrs[ATTR.pathData];
          if (path && path.kind === 1) [path] = values(path.data);
          if (!path) return '';
          const fill = await color(node.attrs[ATTR.fillColor]), stroke = await color(node.attrs[ATTR.strokeColor]);
          return `<path d="${path.text.replace(/[^\w\s.,+-]/g, '')}" fill="${fill || 'none'}" stroke="${stroke || 'none'}" stroke-width="${number(node, 'strokeWidth', 0)}"/>`;
        }
        const inside = (await Promise.all(node.children.map(draw))).join('');
        if (node.name !== 'group') return inside;
        const px = number(node, 'pivotX', 0), py = number(node, 'pivotY', 0);
        return `<g transform="translate(${number(node, 'translateX', 0) + px} ${number(node, 'translateY', 0) + py}) rotate(${number(node, 'rotation', 0)}) scale(${number(node, 'scaleX', 1)} ${number(node, 'scaleY', 1)}) translate(${-px} ${-py})">${inside}</g>`;
      };
      const parts = (await Promise.all(root.children.map(draw))).join('');
      if (!parts) fail('empty vector');
      return `<svg xmlns="http://www.w3.org/2000/svg" width="${SIZE * 2}" height="${SIZE * 2}" viewBox="0 0 ${number(root, 'viewportWidth', 24)} ${number(root, 'viewportHeight', 24)}">${parts}</svg>`;
    }
    // The layers of a drawable, the lowest first.
    return async function layers(value, depth = 0) {
      if (!value || depth > 6) fail('no drawable');
      if (isColor(value.kind)) return [{color: css(value.data)}];
      if (value.kind === 1 || value.kind === 7) {
        const all = values(value.data);
        const sharp = all.filter(v => v.kind === 3 && !/\.xml$/i.test(v.text)).sort((a, b) => rank(b.density) - rank(a.density));
        for (const next of [...sharp, ...all.filter(v => !sharp.includes(v))]) {
          try { return await layers(next, depth + 1); } catch (error) { if (depth > 4) throw error; }
        }
        fail('nothing to draw');
      }
      if (value.kind !== 3 || !zip.has(value.text)) fail('unknown drawable');
      const bytes = await zip.file(value.text), type = pictureType(bytes);
      if (type) return [{blob: new Blob([bytes], {type})}];
      const root = readXml(bytes);
      if (root.name === 'vector') return [{blob: new Blob([await vector(root)], {type: 'image/svg+xml'})}];
      if (root.name === 'adaptive-icon') {
        const out = [];
        for (const name of ['background', 'foreground']) {
          const node = root.children.find(child => child.name === name);
          if (!node) continue;
          const own = node.attrs[ATTR.drawable] || (node.children[0] && (node.children[0].attrs[ATTR.drawable] || node.children[0].attrs[ATTR.src]));
          try { out.push(...await layers(own, depth + 1)); } catch (error) { if (name === 'foreground') throw error; }
        }
        // The system shows only the middle two thirds of each layer.
        return out.map(layer => ({...layer, zoom: 1.5}));
      }
      if (root.name === 'shape') { const inner = root.children.find(c => c.name === 'solid' || c.name === 'gradient'), paint = inner && await color(inner.attrs[ATTR.color] || inner.attrs[ATTR.startColor]); return [{color: paint || fail('shape')}]; }
      const nested = [root, ...root.children, ...root.children.flatMap(c => c.children)].map(n => n.attrs[ATTR.drawable] || n.attrs[ATTR.src]).filter(Boolean);
      const out = [];
      for (const next of nested) out.push(...await layers(next, depth + 1));
      return out.length ? out : fail(root.name);
    };
  }
  const rank = density => density >= 0xfffe ? 1 : density;   // "any" and "none" say nothing about how sharp it is

  // With "quick" only the version is read, for an app that has the rest already.
  async function fromApk(source, quick) {
    const zip = await openZip(source), manifest = readXml(await zip.file('AndroidManifest.xml'));
    let table = null;
    const values = async () => table || (table = readTable(await zip.file('resources.arsc')));
    // A text may be written as it is or as a reference; the one for every language comes first.
    const words = async (value, depth = 0) => {
      if (!value || depth > 6) return '';
      if (value.kind === 3) return value.text.replace(/\s+/g, ' ').trim();
      if (value.kind !== 1 && value.kind !== 7) return value.kind === 16 ? String(value.data) : '';
      const all = (await values())(value.data);
      return words(all.find(v => !v.local) || all[0], depth + 1);
    };
    const attempt = async work => { try { return await work(); } catch (_) { return ''; } };
    const version = (await attempt(() => words(manifest.attrs[ATTR.versionName]))).slice(0, 32);
    if (quick) return {version, name: '', icon: ''};
    const app = manifest.children.find(node => node.name === 'application') || fail('no application');
    const main = app.children.filter(node => node.name === 'activity' || node.name === 'activity-alias');
    let name = '';
    for (const value of [app.attrs[ATTR.label], ...main.map(node => node.attrs[ATTR.label])]) name = name || (await attempt(() => words(value))).slice(0, 80);
    return {version, name, icon: await attempt(async () => iconOf(app, main, reader(zip, await values())))};
  }
  async function iconOf(app, main, layers) {
    for (const value of [app.attrs[ATTR.icon], ...main.map(node => node.attrs[ATTR.icon]), app.attrs[ATTR.roundIcon], app.attrs[ATTR.banner], ...main.map(node => node.attrs[ATTR.banner])]) {
      if (value) try { return await draw(await layers(value)); } catch (_) { /* the next one may do */ }
    }
    return fail('none in the app');
  }

  /* ---------- drawing ---------- */
  const dataUrl = blob => new Promise((resolve, reject) => {
    const file = new FileReader();
    file.onload = () => resolve(file.result); file.onerror = () => reject(file.error);
    file.readAsDataURL(blob);
  });
  async function draw(layers) {
    const canvas = Object.assign(document.createElement('canvas'), {width: SIZE, height: SIZE}), pen = canvas.getContext('2d');
    pen.imageSmoothingQuality = 'high';
    for (const {color, blob, zoom = 1} of layers) {
      if (color) { pen.fillStyle = color; pen.fillRect(0, 0, SIZE, SIZE); continue; }
      const image = new Image();
      image.src = await dataUrl(blob);
      await image.decode();
      const width = image.naturalWidth || SIZE, height = image.naturalHeight || SIZE;
      if (Math.max(width, height) < 48) fail('too small');
      const scale = SIZE * zoom / Math.max(width, height);
      pen.drawImage(image, (SIZE - width * scale) / 2, (SIZE - height * scale) / 2, width * scale, height * scale);
    }
    const dots = pen.getImageData(0, 0, SIZE, SIZE).data;
    let seen = 0;
    for (let i = 3; i < dots.length; i += 16) if (dots[i] > 30) seen++;
    if (seen < 100) fail('blank');
    return canvas.toDataURL('image/png');
  }

  /* ---------- from a link to the APK: the same steps as LinkResolver.java ---------- */
  function linksOf(page, base) {
    const found = [], add = link => { try { const url = new URL(link.replace(/&amp;/g, '&').replace(/\\\//g, '/').trim(), base); if (url.protocol === 'https:' && !found.includes(url.href)) found.push(url.href); } catch (_) { /* not a link */ } };
    for (const pattern of [/["'=(]\s*([^"'<>()\r\n]+?\.apk(?:[?#][^"'<>()\s]*)?)\s*(?=["'>)\s])/gi, /<a\b(?=[^>]*\sdownload\b)[^>]*?\shref\s*=\s*["']?([^"'\s>]+)/gi,
      /<meta[^>]+http-equiv\s*=\s*["']?refresh[^>]*?url\s*=\s*['"]?([^"'>]+)/gi, /(?:location(?:\.href)?\s*=|location\.(?:assign|replace)\s*\(|window\.open\s*\()\s*["']([^"']+)["']/gi, /<iframe[^>]+src\s*=\s*["']?([^"'\s>]+)/gi]) {
      for (const [, link] of page.matchAll(pattern)) if (found.length < 12) add(link);
    }
    return found;
  }
  function picturesOf(page, base) {
    const doc = new DOMParser().parseFromString(page, 'text/html'), found = [];
    const add = link => { try { const url = new URL(link, base); if (url.protocol === 'https:') found.push(url.href); } catch (_) { /* not a link */ } };
    const size = node => /svg/.test(node.getAttribute('type') || node.getAttribute('href')) ? 1000 : parseInt(node.getAttribute('sizes'), 10) || 0;
    for (const node of doc.querySelectorAll('link[rel~="apple-touch-icon"][href]')) add(node.getAttribute('href'));
    for (const node of [...doc.querySelectorAll('link[rel~="icon"][href]')].sort((a, b) => size(b) - size(a))) add(node.getAttribute('href'));
    return found.slice(0, 4);
  }

  // What the page says about itself, unless it is only the site's standard sentence.
  function aboutOf(page) {
    const doc = new DOMParser().parseFromString(page, 'text/html');
    for (const node of doc.querySelectorAll('meta[name="description" i], meta[property="og:description" i]')) {
      let text = (node.getAttribute('content') || '').replace(/\s+/g, ' ').trim().replace(/ - [\w.-]+\/[\w.-]+$/, '');
      if (text.length < 8 || /^(Contribute to |GitHub is where )/.test(text)) continue;
      if (text.length > 160) text = text.slice(0, 159).replace(/\s+\S*$/, '') + '…';
      return text;
    }
    return '';
  }
  // A file has no description, so the page it belongs to is asked: the project on GitHub, or the site's first page.
  function homeOf(link) {
    const url = new URL(link), [, owner, name] = url.pathname.split('/');
    if (url.hostname === 'github.com') return owner && name ? `https://github.com/${owner}/${name}` : '';
    return /(^|\.)(githubusercontent\.com|github\.io|drive\.google\.com|dropbox\.com|mediafire\.com|mega\.nz)$/.test(url.hostname) ? '' : url.origin + '/';
  }

  // "peek(url, from, to, trail)" gives {bytes, url, total, trail}; "trail" carries the cookies from page to page.
  async function find(link, peek, quick) {
    const queue = [{url: link, trail: ''}], seen = new Set(), pictures = [], info = {name: '', version: '', description: '', icon: ''};
    const stop = error => { if (error.status === 401 || error.status === 429) throw error; };
    for (let asked = 0; queue.length && asked < 8;) {
      const step = queue.shift();
      if (seen.has(step.url)) continue;
      seen.add(step.url); asked++;
      let first;
      try { first = await peek(step.url, 0, 400000, step.trail); } catch (error) { stop(error); continue; }
      const b = first.bytes;
      if (b[0] === 0x50 && b[1] === 0x4b && b[2] === 3 && b[3] === 4) {
        const source = {size: first.total, read: async (from, to) => to <= b.length ? b.slice(from, to) : (await peek(first.url, from, to, first.trail)).bytes};
        try { if (first.total) Object.assign(info, await fromApk(source, quick)); } catch (error) { stop(error); }
        break;
      }
      const page = new TextDecoder().decode(b);
      if (!/<(html|head|body|script|meta|a)\b/i.test(page)) continue;
      info.description = info.description || aboutOf(page);
      pictures.push(...picturesOf(page, first.url).map(url => ({url, trail: first.trail})));
      queue.unshift(...linksOf(page, first.url).map(url => ({url, trail: first.trail})));
    }
    if (quick) return info;
    const home = homeOf(link);
    if (!info.description && home && !seen.has(home)) {
      try { info.description = aboutOf(new TextDecoder().decode((await peek(home, 0, 400000, '')).bytes)); } catch (error) { stop(error); }
    }
    for (const {url, trail} of pictures.slice(0, 5)) {
      if (info.icon) break;
      try { info.icon = await picture((await peek(url, 0, 1000000, trail)).bytes); } catch (error) { stop(error); }
    }
    return info;
  }
  function picture(bytes) {
    const type = pictureType(bytes);
    return type ? draw([{blob: new Blob([bytes], {type})}]) : Promise.reject(new Error('icon: not a picture'));
  }
  return {find, picture, fromFile: file => fromApk({size: file.size, read: async (from, to) => new Uint8Array(await file.slice(from, to).arrayBuffer())})};
})();
