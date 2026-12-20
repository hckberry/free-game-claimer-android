// Ported from the "Free Game Claimer" extension logic (Steam + Epic).
(function () {
  if (window.__fgcDone) return; window.__fgcDone = true;
  const host = location.hostname, p = location.pathname;
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const txt = e => (e.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
  const wait = async (f, ms) => {
    const t0 = Date.now();
    for (;;) { const v = f(); if (v) return v; if (Date.now() - t0 > ms) return null; await sleep(400); }
  };

  async function steam() {
    if (p.indexOf('/login') === 0) { Android.onLogin('steam'); return; }

    if (p.indexOf('/agecheck') === 0) {
      const set = (id, pick) => {
        const el = document.getElementById(id); if (!el) return;
        const o = pick([].slice.call(el.options));
        if (o) { el.value = o.value; el.dispatchEvent(new Event('change', { bubbles: true })); }
      };
      set('ageDay', o => o.find(x => x.value === '1') || o[0]);
      set('ageMonth', o => o[0]);
      set('ageYear', o => o.find(x => x.value === '1990') || o[o.length - 1]);
      const b = document.querySelector('#view_product_page_btn'); if (b) b.click();
      return;
    }

    if (p.indexOf('/search') === 0) {
      await wait(() => document.querySelectorAll('div#search_result_container a.search_result_row').length > 0, 15000);
      const links = [].slice.call(document.querySelectorAll('div#search_result_container a.search_result_row:not(.ds_owned)')).map(a => a.href);
      Android.onGames(JSON.stringify(links.filter((v, i) => links.indexOf(v) === i)));
      return;
    }

    if (/^\/(app|sub|bundle)\/\d+/.test(p)) {
      const tEl = document.querySelector('#appHubAppName');
      const title = (tEl ? tEl.textContent : document.title) || '';
      const boxes = document.querySelectorAll('div.game_area_purchase_game');
      for (let i = 0; i < boxes.length; i++) {
        const box = boxes[i];
        const pct = box.querySelector('div.game_purchase_action_bg div.discount_pct');
        if (!pct || pct.textContent.trim() !== '-100%') continue;
        const a = box.querySelector('div.btn_addtocart a');
        const m = a && (a.getAttribute('href') || '').match(/addToCart\(\s*(\d+)\s*\)/i);
        if (!m) continue;
        const form = document.querySelector('form[name="add_to_cart_' + m[1] + '"]');
        const action = form ? (form.getAttribute('action') || '') : '';
        if (!form || action.indexOf('/freelicense/') < 0) { Android.onResult('steam', 'no-form', title); return; }
        const body = new URLSearchParams();
        new FormData(form).forEach((v, k) => { if (typeof v === 'string') body.append(k, v); });
        try {
          const r = await fetch(action, { method: 'POST', body: body, credentials: 'same-origin' });
          if (r.redirected && new URL(r.url).pathname.indexOf('/login') === 0) Android.onResult('steam', 'signedout', title);
          else Android.onResult('steam', r.ok ? 'claimed' : 'failed', title);
        } catch (e) { Android.onResult('steam', 'failed', title); }
        return;
      }
      Android.onResult('steam', 'not-free', title);
    }
  }

  async function epic() {
    const h1 = document.querySelector('h1');
    const title = (h1 ? h1.textContent : document.title) || '';
    const docs = () => {
      const a = [document];
      document.querySelectorAll('iframe').forEach(f => { try { if (f.contentDocument) a.push(f.contentDocument); } catch (e) {} });
      return a;
    };
    const buttons = d => [].slice.call(d.querySelectorAll('button'));
    const res = r => Android.onResult('epic', r, title);

    const CTA = '[data-testid="purchase-cta-button"], button[class*="_sidebarBuyButton_"]';
    const cta = await wait(() => document.querySelector(CTA), 30000);

    // Mature-content gate
    const gate = [].slice.call(document.querySelectorAll('[role="dialog"] button')).find(b => txt(b) === 'continue');
    if (gate && !cta) { gate.click(); await sleep(1500); }

    const signIn = [].slice.call(document.querySelectorAll('a,button')).some(e => txt(e) === 'sign in');
    if (signIn) { Android.onLogin('epic'); return; }
    const c = document.querySelector(CTA);
    if (!c) { res('nocta'); return; }
    const label = txt(c);
    if (label === 'in library' || label === 'owned') { res('owned'); return; }
    if (label !== 'get') { res('priced'); return; }

    c.click();

    const totalOK = d => {
      const lines = (d.body ? d.body.innerText : '').split('\n').map(s => s.trim()).filter(Boolean);
      const i = lines.findIndex(l => /^(order )?total:?$/i.test(l));
      if (i < 0) return null;
      const v = lines[i + 1] || '';
      if (/^free$/i.test(v)) return true;
      const nums = v.match(/\d+(?:[.,]\d+)?/g) || [];
      if (nums.length && nums.every(n => /^0+([.,]0+)?$/.test(n))) return true;
      return false;
    };
    const captcha = () => docs().some(d => [].slice.call(d.querySelectorAll('iframe')).some(f => {
      const s = (f.src || '') + ' ' + (f.title || '');
      if (!/hcaptcha|recaptcha|arkose|funcaptcha/i.test(s)) return false;
      const r = f.getBoundingClientRect();
      return /challenge/i.test(s) && r.height > 100;
    }));

    let placed = false, t1 = Date.now(), noTotalSince = 0;
    while (Date.now() - t1 < 120000) {
      const all = docs();
      for (let i = 0; i < all.length; i++) {
        const t = all[i].body ? all[i].body.innerText : '';
        if (/thanks for your order|it.s all yours|has been added to your library/i.test(t)) { res('claimed'); return; }
      }
      if (captcha()) { res('captcha'); return; }

      for (let i = 0; i < all.length; i++) {
        all[i].querySelectorAll('[role="dialog"]').forEach(dlg => {
          if (/not\s+(supported|compatible)/i.test(dlg.textContent || '')) {
            const b = buttons(dlg).find(x => txt(x) === 'continue'); if (b) b.click();
          }
        });
      }

      let acted = false;
      for (let i = 0; i < all.length && !acted; i++) {
        const b = buttons(all[i]).find(x => !x.disabled &&
          /^(place (your )?order|complete order|(complete |confirm )?purchase|pay now)$/.test(txt(x)));
        if (!b) continue;
        const ok = totalOK(all[i]);
        if (ok === true) { b.click(); placed = true; acted = true; await sleep(1200); }
        else if (ok === false) { res('notfree'); return; }
        else { if (!noTotalSince) noTotalSince = Date.now(); if (Date.now() - noTotalSince > 10000) { res('refused'); return; } }
      }
      if (acted) continue;

      if (placed) {
        for (let i = 0; i < all.length; i++) {
          const b = buttons(all[i]).find(x => !x.disabled && txt(x) === 'i accept');
          if (b) { b.click(); acted = true; await sleep(1000); break; }
        }
      }
      if (!acted) await sleep(600);
    }
    res('timeout');
  }

  (async () => {
    try {
      if (host === 'store.steampowered.com') await steam();
      else if (host === 'store.epicgames.com') await epic();
    } catch (e) {
      Android.onResult(host.indexOf('steam') >= 0 ? 'steam' : 'epic', 'failed', '');
    }
  })();
})();
