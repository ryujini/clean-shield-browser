package com.ryujini.cleanshieldbrowser

/**
 * Injected page scripts. All of them are plain ES5 so they also run on older WebView builds,
 * and they are written as raw Kotlin strings (no dollar interpolation inside).
 */
object Scripts {

    /** Blocks window.open popunders and converts target=_blank links to in-page navigation. */
    val POPUP = """
(function(){
  try{
    if(window.__csPopupHooked) return;
    window.__csPopupHooked = true;
    window.open = function(){
      try{ if(window.CS && window.CS.popupBlocked) window.CS.popupBlocked(); }catch(e){}
      return null;
    };
    document.addEventListener('click', function(e){
      var el = e.target;
      while(el && el.tagName && el.tagName !== 'A'){ el = el.parentElement; }
      if(el && el.tagName === 'A' && (el.target === '_blank' || el.target === '_new')){
        el.target = '_self';
      }
    }, true);
  }catch(e){}
})();
""".trimIndent()

    /**
     * Ad-gateway unwrapping + full-screen transparent overlay guard (v1.1.0).
     *
     * File-hosting sites wrap every download link in clk.sh / adlinkfly style gateways
     * ("1File 누르면 광고"). Those wrappers carry the real URL in a query parameter, so we
     * decode it and navigate straight to the real address. Overlay anchors that cover the
     * screen and exist only to open an ad get their pointer events (and usually their
     * display) removed so a tap reaches the page underneath instead.
     */
    private val GUARD = """
(function(){
  try{
    if(window.__csGuardReady) return;
    window.__csGuardReady = true;

    var GATEWAYS = '__CS_GWHOSTS__'.split('|');

    function isGatewayHost(h){
      if(!h) return false;
      h = h.toLowerCase();
      for(var i = 0; i < GATEWAYS.length; i++){
        var g = GATEWAYS[i];
        if(h === g || h.slice(-(g.length + 1)) === '.' + g) return true;
      }
      return false;
    }
    function hostOf(u){
      try{ return new URL(u, location.href).hostname; }catch(e){ return ''; }
    }
    function b64(s){
      try{ return decodeURIComponent(atob(s)); }catch(e){}
      try{ return atob(s); }catch(e){}
      return null;
    }
    function unwrap(u){
      var parsed;
      try{ parsed = new URL(u, location.href); }catch(e){ return null; }
      var q = parsed.search ? parsed.search.substring(1).split('&') : [];
      var keys = ['url', 'u', 'target', 'dest', 'to', 'link'];
      for(var i = 0; i < q.length; i++){
        var p = q[i].indexOf('=');
        if(p <= 0) continue;
        var k = q[i].substring(0, p).toLowerCase();
        if(keys.indexOf(k) < 0) continue;
        var v = q[i].substring(p + 1).replace(/ /g, '+').trim();
        var queue = [v], seen = {}, hops = 0;
        while(queue.length && hops < 8){
          hops++;
          var cur = (queue.shift() || '').trim();
          if(!cur || seen['k' + cur]) continue;
          seen['k' + cur] = 1;
          if(cur.indexOf('http://') === 0 || cur.indexOf('https://') === 0) return cur;
          var pd;
          try{ pd = decodeURIComponent(cur); }catch(e){ pd = cur; }
          if(pd !== cur) queue.push(pd);
          var bd = b64(cur);
          if(bd && bd.trim()) queue.push(bd);
        }
      }
      return null;
    }
    function isGateway(u){
      if(!u) return false;
      if(isGatewayHost(hostOf(u))) return true;
      var s = u.toLowerCase();
      return s.indexOf('/full?') > -1 && s.indexOf('url=') > -1 && s.indexOf('api=') > -1;
    }
    function fixAnchor(a){
      if(!a || !a.getAttribute) return;
      if(a.getAttribute('data-cs-fixed')) return;
      var href = a.href || '';
      if(!isGateway(href)) return;
      var real = unwrap(href);
      a.setAttribute('data-cs-fixed', '1');
      if(real) a.href = real;
    }
    function scanAnchors(){
      try{
        var list = document.getElementsByTagName('a');
        for(var i = 0; i < list.length && i < 1200; i++) fixAnchor(list[i]);
      }catch(e){}
    }

    // Taps on a gateway link go straight to the real address; the native redirect guard
    // then shows the real host so the user can see it is a file host, not an ad page.
    document.addEventListener('click', function(e){
      var n = e.target;
      while(n && n.tagName && n.tagName !== 'A'){ n = n.parentElement; }
      if(!n || n.tagName !== 'A') return;
      var href = n.href || '';
      if(!isGateway(href)) return;
      var real = unwrap(href);
      if(!real) return;
      e.preventDefault();
      e.stopPropagation();
      location.href = real;
    }, true);

    function isOverlay(el){
      try{
        var tag = el.tagName;
        if(tag === 'IFRAME' || tag === 'VIDEO') return false;
        if(el.getAttribute('data-cs-overlay')) return false;
        var st = window.getComputedStyle(el);
        if(!st || st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') return false;
        if(st.position !== 'fixed' && st.position !== 'absolute') return false;
        var z = parseInt(st.zIndex, 10);
        if(!(z >= 900)) return false;
        var vw = window.innerWidth, vh = window.innerHeight;
        var r = el.getBoundingClientRect();
        if(r.width < vw * 0.85 || r.height < vh * 0.5) return false;
        if(el.querySelector('video,iframe,input,textarea,select,button')) return false;
        var txt = (el.textContent || '').trim();
        if(txt.length > 30) return false;
        return true;
      }catch(e){ return false; }
    }

    function fixOverlays(){
      var n = 0;
      if(!document.body) return 0;
      var all = [];
      try{
        var kids = document.body.children;
        for(var i = 0; i < kids.length && i < 400; i++){
          all.push(kids[i]);
          var sub = kids[i].children;
          for(var j = 0; j < sub.length && j < 40; j++) all.push(sub[j]);
        }
      }catch(e){ return 0; }
      for(var k = 0; k < all.length; k++){
        var el = all[k];
        if(!isOverlay(el)) continue;
        el.setAttribute('data-cs-overlay', '1');
        try{ el.style.setProperty('pointer-events', 'none', 'important'); }catch(e){}
        var txt = (el.textContent || '').trim();
        if(el.tagName === 'A' || txt.length === 0){
          try{ el.style.setProperty('display', 'none', 'important'); }catch(e){}
        }
        n++;
      }
      return n;
    }

    var pending = false;
    var passes = 0;
    function schedule(){
      if(pending) return;
      if(passes > 20) return;
      pending = true;
      setTimeout(function(){
        pending = false;
        passes++;
        try{ scanAnchors(); }catch(e){}
        var n = 0;
        try{ n = fixOverlays(); }catch(e){}
        if(n > 0){
          try{ if(window.CS && window.CS.overlayBlocked) window.CS.overlayBlocked(n); }catch(e){}
        }
      }, 700);
    }

    try{
      if(document.body){
        var mo = new MutationObserver(schedule);
        mo.observe(document.body, { childList: true, subtree: true });
      }
    }catch(e){}
    schedule();
    setTimeout(schedule, 1500);
    setTimeout(schedule, 4000);
  }catch(e){}
})();
""".trimIndent()

    fun guard(): String = GUARD.replace("__CS_GWHOSTS__", AdBlocker.gatewayHostList())

    /** Finds playable videos from the DOM and from resource timing, and hooks fetch/XHR. */
    val VIDEO = """
(function(){
  function report(list){
    try{ if(window.CS && window.CS.onMedia) window.CS.onMedia(JSON.stringify(list)); }catch(e){}
  }
  function isMedia(u){
    if(!u) return false;
    if(u.indexOf('blob:') === 0 || u.indexOf('data:') === 0) return false;
    var lower = u.toLowerCase();
    return /\.(m3u8|mp4|webm|m4v|mpd)(\?|#|${'$'})/i.test(lower);
  }
  function scan(){
    var out = [], seen = {};
    function add(u, type, note){
      if(!isMedia(u)) return;
      var key = u.split('#')[0];
      if(seen[key]) return;
      seen[key] = 1;
      out.push({url: u, type: type || '', note: note || ''});
    }
    try{
      var vs = document.querySelectorAll('video');
      for(var i = 0; i < vs.length; i++){
        var v = vs[i];
        var dur = (v.duration && isFinite(v.duration)) ? Math.round(v.duration) : 0;
        if(dur > 0 && dur < 4) continue;
        var note = dur > 0 ? (dur + '초') : '';
        add(v.currentSrc || v.src, '', note);
        var ss = v.querySelectorAll('source');
        for(var j = 0; j < ss.length; j++){ add(ss[j].src, ss[j].type || '', note); }
      }
    }catch(e){}
    try{
      var es = performance.getEntriesByType('resource');
      for(var k = 0; k < es.length && k < 500; k++){ add(es[k].name, '', '페이지 요청'); }
    }catch(e){}
    if(out.length) report(out);
    reportEmbeds();
  }
  function reportEmbeds(){
    var found = [];
    try{
      var fs = document.querySelectorAll('iframe');
      for(var i = 0; i < fs.length; i++){
        var s = (fs[i].src || '').toLowerCase();
        if(s.indexOf('youtube.com/embed') > -1 || s.indexOf('youtube-nocookie.com/embed') > -1 ||
           s.indexOf('youtu.be/') > -1 || s.indexOf('player.vimeo.com') > -1){
          found.push({kind: 'embed', url: fs[i].src || ''});
        }
      }
    }catch(e){}
    if(found.length){
      try{ if(window.CS && window.CS.onUnsupported) window.CS.onUnsupported(JSON.stringify(found)); }catch(e){}
    }
  }
  // A blob: currentSrc means the player hands pieces to MSE itself (hls.js / video.js):
  // there is no file URL at all, so say that instead of leaving the icon dim.
  function reportMse(){
    try{
      var vs = document.querySelectorAll('video');
      for(var i = 0; i < vs.length; i++){
        var v = vs[i];
        var src = v.currentSrc || v.src || '';
        if(src.indexOf('blob:') !== 0) continue;
        var dur = (v.duration && isFinite(v.duration)) ? v.duration : 0;
        if(dur > 0 && dur < 4) continue;
        try{ if(window.CS && window.CS.onMse) window.CS.onMse(); }catch(e){}
        return;
      }
    }catch(e){}
  }
  window.__csVideoScan = scan;
  window.__csReportEmbeds = reportEmbeds;
  window.__csReportMse = reportMse;
  scan();
  reportMse();
  setTimeout(function(){ scan(); reportMse(); }, 1200);
  setTimeout(function(){ scan(); reportMse(); }, 3500);
  setTimeout(reportMse, 8000);
  try{
    if(!window.__csFetchHooked){
      window.__csFetchHooked = true;
      var of = window.fetch;
      if(of){
        window.fetch = function(){
          try{
            var a = arguments[0];
            var u = (a && a.url) ? a.url : a;
            if(typeof u === 'string' && isMedia(u)) report([{url: u, type: '', note: '동영상 요청'}]);
          }catch(e){}
          return of.apply(this, arguments);
        };
      }
      var xp = window.XMLHttpRequest && window.XMLHttpRequest.prototype.open;
      if(xp){
        window.XMLHttpRequest.prototype.open = function(m, u){
          try{ if(typeof u === 'string' && isMedia(u)) report([{url: u, type: '', note: '동영상 요청'}]); }catch(e){}
          return xp.apply(this, arguments);
        };
      }
    }
  }catch(e){}
})();
""".trimIndent()

    /**
     * YouTube (v1.3.0 → v1.4.0): hide the ad slots, skip video ads automatically, and keep the
     * player running when the screen goes away.
     *
     * The request side lives in [AdBlocker.isYouTubeAd]; this script only handles what the
     * player draws and does on the page. Neither touches /youtubei/v1/player or
     * googlevideo.com, so the video itself still loads and plays.
     *
     * 배경 재생은 두 겹으로 지킵니다. (1) 유튜브에 페이지가 "보이는 중"이라고 알려 주는
     * 속성(hidden/visibilityState)과, 그것을 바꾸는 이벤트(visibilitychange/blur/pagehide)를
     * 막고, (2) 그래도 플레이어가 스스로 멈추면 진짜로 숨겨진 동안에만 다시 재생합니다.
     * 사용자가 직접 멈춘 것은 8초 동안 건드리지 않습니다.
     */
    fun youtube(backgroundPlay: Boolean = true): String =
        YOUTUBE.replace("__CS_BG_DEFAULT__", if (backgroundPlay) "true" else "false")

    /** 배경 재생 스위치를 페이지 이동 없이 바로 켜고 끕니다. */
    fun bgToggle(on: Boolean): String {
        val value = if (on) "true" else "false"
        return "try{if(window.__csBg){window.__csBg.on=" + value +
            "; if(!" + value + "){window.__csBg.since=0; window.__csBg.userPause=0;}}}catch(e){}"
    }

    val YOUTUBE = """
(function(){
  try{
    if(window.__csYtReady) return;
    window.__csYtReady = true;

    var HIDE = [
      'ytd-ad-slot-renderer',
      'ytd-display-ad-renderer',
      'ytd-promoted-sparkles-web-renderer',
      'ytd-promoted-video-renderer',
      'ytd-banner-promo-renderer',
      'ytd-statement-banner-renderer',
      'ytd-in-feed-ad-layout-renderer',
      'ytd-companion-slot-renderer',
      'ytd-search-pyv-renderer',
      'ytd-engagement-panel-section-list-renderer[target-id="engagement-panel-ads"]',
      'ytm-promoted-sparkles-web-renderer',
      'ytm-promoted-video-renderer',
      'ytm-companion-slot-renderer',
      'ytm-companion-ad-renderer',
      '#masthead-ad',
      '#player-ads',
      '#panels ytd-ad-slot-renderer',
      '.ytp-ad-overlay-container',
      '.ytp-ad-overlay-slot',
      '.ytp-ad-image-overlay',
      '.ytp-ad-text-overlay',
      '.ytp-ad-progress-list',
      '.ytp-ad-module'
    ];

    function addCss(){
      try{
        if(document.getElementById('__cs_yt_css')) return;
        var css = '';
        for(var i = 0; i < HIDE.length; i++){ css += HIDE[i] + '{display:none !important;}\n'; }
        var st = document.createElement('style');
        st.id = '__cs_yt_css';
        st.type = 'text/css';
        st.appendChild(document.createTextNode(css));
        var root = document.head || document.documentElement;
        if(root) root.appendChild(st);
      }catch(e){}
    }

    function q(sel){
      try{ return document.querySelector(sel); }catch(e){ return null; }
    }

    function clickAll(sel){
      try{
        var list = document.querySelectorAll(sel);
        for(var i = 0; i < list.length && i < 20; i++){
          var el = list[i];
          if(!el) continue;
          try{
            if(el.click) el.click();
            else if(el.dispatchEvent) el.dispatchEvent(new MouseEvent('click', {bubbles: true, cancelable: true}));
          }catch(e){}
        }
      }catch(e){}
    }

    function adShowing(){
      var p = q('.html5-video-player');
      if(!p || !p.classList) return false;
      return p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');
    }

    var mutedByUs = false;

    function unmute(){
      if(!mutedByUs) return;
      mutedByUs = false;
      var v = q('video');
      if(v){ try{ v.muted = false; }catch(e){} }
    }

    function tick(){
      try{
        if(!adShowing()){ unmute(); return; }
        var v = q('video');
        if(v){
          if(!v.muted){ try{ v.muted = true; mutedByUs = true; }catch(e){} }
          try{
            var d = v.duration;
            // A served ad has a finite length; live segments report Infinity.
            if(isFinite(d) && d > 0 && v.currentTime < d - 0.5){ v.currentTime = d; }
          }catch(e){}
          try{ if(v.paused){ v.play(); } }catch(e){}
        }
        clickAll('.ytp-ad-skip-button');
        clickAll('.ytp-ad-skip-button-modern');
        clickAll('.ytp-skip-ad-button');
        clickAll('.ytp-ad-skip-button-container button');
        clickAll('.ytp-ad-skip-button-slot button');
        clickAll('.ytp-ad-overlay-close-button');
        clickAll('button[class*="skip"]');
      }catch(e){}
    }

    function boot(){
      addCss();
      try{
        if(document.body && !window.__csYtObserver){
          window.__csYtObserver = new MutationObserver(function(){ addCss(); });
          window.__csYtObserver.observe(document.body, {childList: true, subtree: true});
        }
      }catch(e){}
    }

    // --- background play (v1.4.0) --------------------------------------------
    // 유튜브는 document.hidden / visibilityState 를 보고 스스로 멈춥니다. 그것을 "보이는 중"
    // 으로 고정하고, 화면이 꺼질 때 오는 이벤트도 유튜브에는 전달하지 않습니다.
    var bg = {on: __CS_BG_DEFAULT__, since: 0, userPause: 0};
    window.__csBg = bg;

    var realHiddenDesc = null;
    try{ realHiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden'); }catch(e){}
    if(!realHiddenDesc){ try{ realHiddenDesc = Object.getOwnPropertyDescriptor(document, 'hidden'); }catch(e){} }
    function realHidden(){
      try{ if(realHiddenDesc && realHiddenDesc.get) return !!realHiddenDesc.get.call(document); }catch(e){}
      return false;
    }

    function lock(name){
      var get = function(){
        var isFlag = (name === 'hidden' || name === 'webkitHidden');
        if(bg.on) return isFlag ? false : 'visible';
        var real = realHidden();
        return isFlag ? real : (real ? 'hidden' : 'visible');
      };
      try{ Object.defineProperty(document, name, {configurable: true, get: get}); }catch(e){}
      try{ Object.defineProperty(Document.prototype, name, {configurable: true, get: get}); }catch(e){}
    }
    lock('hidden');
    lock('visibilityState');
    lock('webkitHidden');
    lock('webkitVisibilityState');

    // 진짜 숨김 여부는 우리끼리 기억합니다(유튜브에는 안 알립니다).
    try{
      document.addEventListener('visibilitychange', function(){
        try{ bg.since = realHidden() ? Date.now() : 0; }catch(e){ bg.since = 0; }
      }, true);
    }catch(e){}

    function muteEvent(type){
      var handler = function(e){
        if(!bg.on) return;
        try{ e.stopImmediatePropagation(); }catch(t){}
      };
      try{ document.addEventListener(type, handler, true); }catch(e){}
      try{ window.addEventListener(type, handler, true); }catch(e){}
    }
    muteEvent('visibilitychange');
    muteEvent('webkitvisibilitychange');
    muteEvent('pagehide');
    muteEvent('freeze');
    muteEvent('blur');

    // 사용자가 직접 누른 멈춤은 건드리지 않도록 따로 적어 둡니다.
    try{
      document.addEventListener('pause', function(e){
        try{
          var v = e.target;
          if(!v || v.tagName !== 'VIDEO') return;
          var active = false;
          try{ active = !!(navigator.userActivation && navigator.userActivation.isActive); }catch(t){}
          if(active) bg.userPause = Date.now();
        }catch(t){}
      }, true);
    }catch(e){}

    // 화면이 꺼져 유튜브가 스스로 멈췄을 때만 조용히 다시 재생합니다.
    function keepPlaying(){
      try{
        if(!bg.on || !bg.since) return;
        if(Date.now() - bg.userPause < 8000) return;
        if(adShowing()) return;
        var v = q('video');
        if(!v) return;
        if(!v.paused || v.ended) return;
        if(!isFinite(v.duration) || v.duration <= 0) return;
        if(v.readyState < 2) return;
        if(bg.since > 0 && Date.now() - bg.since < 600) return;
        var p = v.play();
        if(p && p.catch) p.catch(function(){});
      }catch(e){}
    }

    boot();
    tick();
    setInterval(function(){ try{ boot(); }catch(e){} }, 1000);
    setInterval(function(){ try{ tick(); }catch(e){} }, 350);
    setInterval(function(){ try{ keepPlaying(); }catch(e){} }, 1000);
  }catch(e){}
})();
""".trimIndent()

    /**
     * 🔊 읽어 주기용 본문만 뽑기 (v1.3.0).
     *
     * article / main / [role=main] 처럼 본문인 영역을 먼저 보고, 그것도 없으면 진행되는
     * 문단(<p>)을 모읍니다. nav·header·footer·aside·광고 블록은 지우고 돌려줍니다.
     * 결과는 문자열 하나이고, 본문이 없으면 빈 문자열입니다.
     */
    val TTS_EXTRACT = """
window.__csTtsExtract = function(){
  function textOf(el){
    if(!el) return '';
    try{
      var clone = el.cloneNode(true);
      var junk = clone.querySelectorAll('script,style,noscript,iframe,nav,header,footer,aside,form,button,input,select,textarea,template,[role="navigation"],[role="banner"],[role="contentinfo"],[role="complementary"],[aria-hidden="true"],.ad,.ads,.advert,.advertisement,[class*="advert"],[id*="advert"],[class*="banner"],[class*="share"],[class*="related"],[class*="comment"]');
      for(var i = 0; i < junk.length; i++){
        try{ junk[i].parentNode.removeChild(junk[i]); }catch(e){}
      }
      var t = clone.innerText || clone.textContent || '';
      return t.replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
    }catch(e){ return ''; }
  }

  var sels = ['article','main','[role="main"]','[itemprop="articleBody"]','#articleBody','.article-body','.articleBody','.post-content','.entry-content','.article-content','#content','.content','.post-body'];
  var best = '';
  for(var s = 0; s < sels.length; s++){
    var list = document.querySelectorAll(sels[s]);
    for(var i = 0; i < list.length && i < 8; i++){
      var t = textOf(list[i]);
      if(t.length > best.length) best = t;
    }
  }

  if(best.length < 400){
    var ps = document.querySelectorAll('p');
    var parts = [], total = 0;
    for(var p = 0; p < ps.length && p < 900 && total < 12000; p++){
      var pt = textOf(ps[p]);
      if(pt.length < 40) continue;
      var up = ps[p].parentElement, depth = 0, skip = false;
      while(up && depth < 8){
        var tag = (up.tagName || '').toUpperCase();
        var role = up.getAttribute ? (up.getAttribute('role') || '') : '';
        if(tag === 'NAV' || tag === 'FOOTER' || tag === 'ASIDE' || tag === 'HEADER' || role === 'navigation' || role === 'complementary'){
          skip = true;
          break;
        }
        up = up.parentElement;
        depth++;
      }
      if(skip) continue;
      parts.push(pt);
      total += pt.length;
    }
    var joined = parts.join('\n');
    if(joined.length > best.length) best = joined;
  }

  if(!best || best.length < 60) return '';
  return best.slice(0, 12000);
};
""".trimIndent()

    /**
     * EN 버튼용: 웹페이지 안에서 마지막으로 입력하던 칸 기억하기 (v1.5.0).
     *
     * 툴바의 EN 을 누르면 WebView 가 포커스를 잃어 document.activeElement 가 body 로 바뀝니다.
     * 그래서 focusin 을 듣고 [input / textarea / contenteditable] 칸을 window.__csLastInput 에
     * 남겨 두었다가, 그 칸의 글자를 읽고(__csEnGet) 영어로 바꿔 넣습니다(__csEnSet).
     *
     * 값을 넣을 때 el.value = ... 만 하면 React·Vue·SPA 검색창(구글·유튜브 등)이 바뀐 것을
     * 모르므로, 네이티브 setter 를 부르고 input·change 이벤트를 직접 던집니다.
     */
    val EN_FIELD = """
(function(){
  try{
    if(window.__csEnReady) return;
    window.__csEnReady = true;

    function isEditable(el){
      if(!el || !el.tagName) return false;
      var tag = el.tagName.toUpperCase();
      if(tag === 'TEXTAREA') return true;
      if(tag === 'INPUT'){
        var t = 'text';
        try{ if(el.getAttribute) t = (el.getAttribute('type') || 'text').toLowerCase(); }catch(e){}
        return t === '' || t === 'text' || t === 'search' || t === 'email' || t === 'url' || t === 'tel';
      }
      try{ if(el.isContentEditable) return true; }catch(e){}
      return false;
    }

    document.addEventListener('focusin', function(e){
      try{ if(isEditable(e.target)) window.__csLastInput = e.target; }catch(t){}
    }, true);

    window.__csEnEditable = isEditable;

    window.__csEnTarget = function(){
      try{
        var a = document.activeElement;
        if(isEditable(a)) return a;
      }catch(e){}
      var last = window.__csLastInput;
      try{ if(last && last.isConnected !== false && last.tagName) return last; }catch(e){}
      return null;
    };

    window.__csEnGet = function(){
      var el = window.__csEnTarget();
      if(!el) return JSON.stringify({found:false, text:''});
      var text = '';
      try{
        if(el.isContentEditable) text = el.innerText || el.textContent || '';
        else text = (el.value === null || el.value === undefined) ? '' : String(el.value);
      }catch(e){}
      return JSON.stringify({found:true, text:text.slice(0, 2000)});
    };

    function fire(el, value){
      var ev = null;
      try{
        ev = new InputEvent('input', {bubbles:true, cancelable:true, data:value, inputType:'insertText'});
      }catch(e){ ev = null; }
      if(!ev){
        try{ ev = new Event('input', {bubbles:true, cancelable:true}); }catch(e){ ev = null; }
      }
      if(ev) el.dispatchEvent(ev);
      try{ el.dispatchEvent(new Event('change', {bubbles:true})); }catch(e){}
    }

    window.__csEnSet = function(english){
      if(typeof english !== 'string') return false;
      var el = window.__csEnTarget();
      if(!el) return false;
      try{
        if(el.isContentEditable){
          el.textContent = english;
          fire(el, english);
          try{ el.focus(); }catch(e){}
          return true;
        }
        var tag = el.tagName.toUpperCase();
        var proto = (tag === 'TEXTAREA') ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
        var desc = null;
        try{ desc = Object.getOwnPropertyDescriptor(proto, 'value'); }catch(e){}
        if(desc && desc.set) desc.set.call(el, english);
        else el.value = english;
        fire(el, english);
        try{ el.focus(); }catch(e){}
        try{ el.setSelectionRange(english.length, english.length); }catch(e){}
        return true;
      }catch(e){ return false; }
    };
  }catch(e){}
})();
""".trimIndent()

    /** 웹페이지 칸의 글자를 읽어 오는 호출. 결과는 {found, text} JSON 문자열입니다. */
    val EN_GET = "(function(){try{return (window.__csEnGet ? window.__csEnGet() : '');}catch(e){return '';}})();"

    /** 웹페이지 칸에 영어를 넣는 호출. payload 는 JSON 으로 감싼 문자열입니다. */
    fun enSet(payload: String): String {
        return "(function(){try{return (window.__csEnSet ? window.__csEnSet(" + payload +
            ") : false);}catch(e){return false;}})();"
    }

    /**
     * In-place Korean translation of visible text nodes.
     * __csTranslate() returns 'PENDING' | 'RESTORED' | 'EMPTY' so the native side can
     * translate the returned string without unwrapping nested JSON.
     */
    val TRANSLATE = """
(function(){
  if(window.__csTranslateReady) return;
  window.__csTranslateReady = true;
  var state = {on: false, nodes: [], orig: new Map()};

  function accepted(n){
    if(!n.nodeValue || !n.nodeValue.trim()) return false;
    var p = n.parentElement;
    if(!p) return false;
    var tag = p.tagName;
    if(tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'TEXTAREA' ||
       tag === 'CODE' || tag === 'PRE' || tag === 'KBD' || tag === 'SVG' || tag === 'CANVAS') return false;
    try{
      var st = window.getComputedStyle(p);
      if(st.display === 'none' || st.visibility === 'hidden') return false;
    }catch(e){}
    return true;
  }

  function collect(){
    var out = [];
    if(!document.body) return out;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
    while(w.nextNode()){
      if(accepted(w.currentNode)) out.push(w.currentNode);
    }
    return out;
  }

  window.__csTranslate = function(){
    if(state.on){
      for(var a = 0; a < state.nodes.length; a++){
        var n0 = state.nodes[a];
        var o0 = state.orig.get(n0);
        if(o0 !== undefined) n0.nodeValue = o0;
      }
      state.on = false;
      state.nodes = [];
      state.orig = new Map();
      return 'RESTORED';
    }
    var nodes = collect();
    var items = [];
    var seen = {};
    for(var i = 0; i < nodes.length && items.length < 300; i++){
      var t = (nodes[i].nodeValue || '').trim();
      if(t.length < 2) continue;
      if(!/[A-Za-z\u00C0-\u024F\u3040-\u30ff\u4e00-\u9fff\uac00-\ud7af]/.test(t)) continue;
      var key = t.slice(0, 120);
      if(seen[key]) continue;
      seen[key] = 1;
      items.push({id: key, text: t.length > 800 ? t.slice(0, 800) : t});
    }
    if(!items.length) return 'EMPTY';
    state.nodes = nodes;
    state.orig = new Map();
    for(var j = 0; j < nodes.length; j++){ state.orig.set(nodes[j], nodes[j].nodeValue); }
    state.on = true;
    try{ window.CS.translate(JSON.stringify(items)); }catch(e){ return 'EMPTY'; }
    return 'PENDING';
  };

  window.__csApplyTranslations = function(json){
    var m;
    try{ m = JSON.parse(json); }catch(e){ return; }
    for(var i = 0; i < state.nodes.length; i++){
      var n = state.nodes[i];
      var o = state.orig.get(n);
      if(o === undefined) continue;
      var t = (o || '').trim();
      var key = t.slice(0, 120);
      var tr = m[key];
      if(tr) n.nodeValue = (o || '').replace(t, tr);
    }
  };
})();
""".trimIndent()
}
