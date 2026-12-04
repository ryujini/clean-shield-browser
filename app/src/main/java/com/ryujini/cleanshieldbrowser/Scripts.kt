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
     * 유튜브 광고 0초 차단 (v2.2.3 → v2.3.4 문서 시작 방식).
     *
     * v2.3.4 (사용자 지시): 앱이 유튜브 HTML 을 대신 받아 고치던 방식을 걷어 내고,
     * **유튜브 스크립트가 실행되기 직전(0ms)** 에 이 스크립트를 걸어 광고 정보를 미리 지웁니다
     * (`WebViewCompat.addDocumentStartJavaScript`). 그래서 페이지가 그려지기 전부터 광고 자리가
     * 비어 있어, 광고가 1~2초 멈춰 선 화면이 보였다가 넘어가는 일이 없습니다.
     *  1. `JSON.parse` — 유튜브가 받아 온 재생 정보(JSON)를 객체로 만드는 순간 지웁니다.
     *  2. `Response.prototype.json` — fetch 로 받은 응답을 객체로 읽는 경우도 함께 지웁니다.
     *  3. `window.fetch` — `/youtubei/v1/player` 응답 본문(글자)에서 지웁니다.
     *  4. `XMLHttpRequest` — 같은 응답을 옛 방식으로 받아 가는 경우도 똑같이 지웁니다.
     *  5. `ytInitialPlayerResponse` — 페이지가 직접 넣는 재생 정보에서도 지웁니다.
     * 지우는 필드는 [YouTubeAdJson.AD_FIELDS] 와 같습니다(adPlacements · playerAds · adSlots ·
     * adBreakHeartbeatParams). 광고가 붙지 않으면 건널 것도 없어 0초에 바로 영상이 시작됩니다.
     *
     * 영상 주소(`streamingData`)와 재생 가능 여부(`playabilityStatus`)는 건드리지 않습니다.
     * 모양이 다른 응답은 원문 그대로 넘겨 재생을 막지 않습니다. 스위치(`유튜브 광고 차단`)가
     * 꺼져 있으면 이 스크립트를 아예 등록하지 않아, 유튜브 광고가 정상적으로 나옵니다.
     */
    val YOUTUBE_AD_HOOK = """
(function(){
  try{
    // 문서 시작 스크립트는 이 WebView 가 여는 모든 페이지에 걸립니다. 유튜브 문서가 아니면
    // 곧바로 빠져나가 다른 사이트에는 아무 흔적도 남기지 않습니다.
    var h = '';
    try{ h = (location.hostname || '').toLowerCase(); }catch(e){ h = ''; }
    if(!(/(^|\.)youtube\.com$/.test(h) || /(^|\.)youtube-nocookie\.com$/.test(h))) return;
    if(window.__csYtAd0) return;
    window.__csYtAd0 = true;

    var FIELDS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams'];
    var MAX_DEPTH = 4;

    function isPlayerUrl(u){
      try{
        if(typeof u !== 'string') return false;
        return u.indexOf('/youtubei/v1/player') >= 0;
      }catch(e){ return false; }
    }

    function hasAds(text){
      try{
        for(var i = 0; i < FIELDS.length; i++){
          if(text.indexOf('"' + FIELDS[i] + '"') >= 0) return true;
        }
      }catch(e){}
      return false;
    }

    function isArray(v){
      return Object.prototype.toString.call(v) === '[object Array]';
    }

    function dropOwn(obj){
      var changed = false;
      for(var i = 0; i < FIELDS.length; i++){
        try{
          if(Object.prototype.hasOwnProperty.call(obj, FIELDS[i])){
            try{ delete obj[FIELDS[i]]; }catch(e){ obj[FIELDS[i]] = undefined; }
            changed = true;
          }
        }catch(e){}
      }
      return changed;
    }

    function strip(obj, depth){
      try{
        if(!obj || typeof obj !== 'object') return false;
        if(depth > MAX_DEPTH) return false;
        var changed = dropOwn(obj);
        if(isArray(obj)){
          for(var a = 0; a < obj.length; a++){
            if(strip(obj[a], depth + 1)) changed = true;
          }
          return changed;
        }
        for(var k in obj){
          try{
            if(!Object.prototype.hasOwnProperty.call(obj, k)) continue;
            var v = obj[k];
            if(v && typeof v === 'object'){
              if(strip(v, depth + 1)) changed = true;
            }
          }catch(e){}
        }
        return changed;
      }catch(e){ return false; }
    }

    function stripText(text){
      try{
        if(!text || !hasAds(text)) return text;
        var start = text.indexOf('{');
        if(start < 0) return text;
        var prefix = text.substring(0, start);
        var root = JSON.parse(text.substring(start));
        if(!strip(root, 0)) return text;
        return prefix + JSON.stringify(root);
      }catch(e){ return text; }
    }

    // 1) JSON.parse — 유튜브가 재생 정보를 JSON 글자에서 객체로 만드는 순간 지웁니다.
    //      (문자열에 광고 자리가 있을 때만 손대므로 다른 JSON 은 그대로입니다.)
    try{
      var realParse = JSON.parse;
      JSON.parse = function(text, reviver){
        var value = realParse.apply(this, arguments);
        try{
          if(typeof text === 'string' && hasAds(text)) strip(value, 0);
        }catch(e){}
        return value;
      };
    }catch(e){}

    // 2) Response.prototype.json — fetch 응답을 .json() 으로 읽는 경우.
    try{
      var R = window.Response;
      var realJson = R && R.prototype && R.prototype.json;
      if(realJson){
        R.prototype.json = function(){
          var self = this;
          return realJson.apply(self, arguments).then(function(value){
            try{ strip(value, 0); }catch(e){}
            return value;
          });
        };
      }
    }catch(e){}

    // 3) fetch
    try{
      var realFetch = window.fetch;
      if(realFetch){
        window.fetch = function(input, init){
          var url = '';
          try{ url = (typeof input === 'string') ? input : ((input && input.url) || ''); }catch(e){}
          var promise = realFetch.apply(this, arguments);
          if(!isPlayerUrl(url) || !promise || !promise.then) return promise;
          return promise.then(function(response){
            try{
              if(!response || typeof response.clone !== 'function') return response;
              return response.clone().text().then(function(text){
                var fixed = stripText(text);
                if(fixed === text) return response;
                return new Response(fixed, {
                  status: response.status,
                  statusText: response.statusText,
                  headers: response.headers
                });
              }).catch(function(){ return response; });
            }catch(e){ return response; }
          });
        };
      }
    }catch(e){}

    // 4) XMLHttpRequest
    try{
      var XP = XMLHttpRequest.prototype;
      var realOpen = XP.open;
      var realSend = XP.send;
      XP.open = function(method, url){
        try{ this.__csUrl = url; }catch(e){}
        return realOpen.apply(this, arguments);
      };
      XP.send = function(){
        try{
          var xhr = this;
          if(isPlayerUrl(xhr.__csUrl)){
            xhr.addEventListener('readystatechange', function(){
              try{
                if(xhr.readyState !== 4 || xhr.__csFixed) return;
                var text = xhr.responseText;
                var fixed = stripText(text);
                if(fixed === text) return;
                xhr.__csFixed = true;
                try{
                  Object.defineProperty(xhr, 'responseText', { configurable: true, get: function(){ return fixed; } });
                }catch(e){}
                // v2.3.0 (요구사항 2·8): responseType 이 'json' 인 호출에 **문자열**을 돌려주면
                // 유튜브 스크립트가 .playabilityStatus 를 읽다가 멈춰 하얀 화면이 됩니다.
                // 그런 호출에는 원래 형식(객체)으로 돌려줍니다.
                try{
                  Object.defineProperty(xhr, 'response', {
                    configurable: true,
                    get: function(){
                      try{
                        if(xhr.responseType === 'json') return JSON.parse(fixed);
                      }catch(e){}
                      return fixed;
                    }
                  });
                }catch(e){}
              }catch(e){}
            }, true);
          }
        }catch(e){}
        return realSend.apply(this, arguments);
      };
    }catch(e){}

    // 5) ytInitialPlayerResponse (페이지가 직접 넣는 재생 정보)
    var initial = null;
    try{ initial = window.ytInitialPlayerResponse || null; }catch(e){}
    try{
      Object.defineProperty(window, 'ytInitialPlayerResponse', {
        configurable: true,
        get: function(){ return initial; },
        set: function(value){
          try{ strip(value, 0); }catch(e){}
          initial = value;
        }
      });
    }catch(e){}
    try{ if(initial) strip(initial, 0); }catch(e){}

    // 6) 플레이어가 나중에 다시 채우는 경우를 몇 초 더 지켜봅니다(맨 위 필드만 싸게 확인).
    var ticks = 0;
    var timer = setInterval(function(){
      ticks++;
      try{ if(initial) dropOwn(initial); }catch(e){}
      try{
        var player = window.ytplayer;
        if(player && player.args && player.args.player_response){
          dropOwn(player.args.player_response);
        }
      }catch(e){}
      // v2.3.0 (요구사항 8): 첫 화면 정보(ytInitialData)에 섞여 오는 광고 칸도 걷어 냅니다.
      try{
        var data = window.ytInitialData;
        if(data){ dropOwn(data); }
      }catch(e){}
      if(ticks >= 30){ clearInterval(timer); }
    }, 1000);
  }catch(e){}
})();
""".trimIndent()

    /**
     * 유튜브 광고 오버레이를 **첫 페인트 전부터** 숨기는 선택자 (v2.2.4, 요구사항 3).
     *
     * 지금까지는 페이지가 다 그려진 뒤 [YOUTUBE] 스크립트가 CSS 를 붙였습니다. 그 사이에
     * 광고 오버레이가 한 번 번쩍 떴다가 사라져 사용자 눈에 "광고가 지워지는 모습"이 보였습니다.
     * 이제는 (1) 유튜브 HTML 응답의 `<head>` 맨 앞에 이 CSS 를 직접 넣고,
     * (2) 못 넣었을 때를 위해 페이지가 시작되는 죽시 이 스크립트로 넣습니다.
     * [YOUTUBE] 의 숨김 목록도 이 목록을 그대로 씁니다(단위 테스트가 같은지 확인합니다).
     */
    val YOUTUBE_AD_HIDE_SELECTORS = listOf(
        ".ytp-ad-overlay-container",
        ".ytp-ad-overlay-slot",
        ".ytp-ad-image-overlay",
        ".ytp-ad-text-overlay",
        ".ytp-ad-progress-list",
        ".ytp-ad-module",
        ".ytp-ad-player-overlay",
        ".ytp-ad-player-overlay-layout",
        ".ytp-ad-survey",
        ".ytp-ad-action-interstitial",
        "ytm-promoted-sparkles-web-renderer",
        "ytm-promoted-video-renderer",
        "ytm-promoted-sparkles-text-search-renderer",
        "ytm-companion-slot-renderer",
        "ytm-companion-ad-renderer",
        "ytd-ad-slot-renderer",
        "ytd-display-ad-renderer",
        "ytd-promoted-sparkles-web-renderer",
        "ytd-promoted-video-renderer",
        "ytd-in-feed-ad-layout-renderer",
        "#masthead-ad",
        "#player-ads"
    )

    /** [YOUTUBE_AD_HIDE_SELECTORS] 를 그대로 CSS 로 적은 것. */
    val YOUTUBE_AD_CSS: String = buildString {
        for (selector in YOUTUBE_AD_HIDE_SELECTORS) {
            append(selector).append("{display:none !important}\n")
        }
    }

    /**
     * 유튜브 광고 CSS 를 페이지가 시작되는 즉시 심습니다 (v2.2.4, 요구사항 3).
     * `onPageStarted` 시점에는 아직 `<head>` 가 없을 수 있어, 생길 때까지 20ms 간격으로
     * 붙입니다(최대 40번 = 0.8초). 첫 화면이 그려지기 전에 붙으므로 광고가 번쩍이지 않습니다.
     */
    val YOUTUBE_EARLY_STYLE: String = """
(function(){
  try{
    // v2.3.4: 문서 시작 스크립트로도 쓰이므로(모든 페이지에 걸림) 유튜브 문서에서만 돕니다.
    var h = '';
    try{ h = (location.hostname || '').toLowerCase(); }catch(e){ h = ''; }
    if(!(/(^|\.)youtube\.com$/.test(h) || /(^|\.)youtube-nocookie\.com$/.test(h))) return;
    var ID = '__cs_yt_early';
    var CSS = __CS_CSS__;
    function apply(){
      try{
        if(document.getElementById(ID)) return true;
        var root = document.head || document.documentElement;
        if(!root) return false;
        var st = document.createElement('style');
        st.id = ID;
        st.type = 'text/css';
        st.appendChild(document.createTextNode(CSS));
        if(root.insertBefore) root.insertBefore(st, root.firstChild);
        else root.appendChild(st);
        return true;
      }catch(e){ return false; }
    }
    if(apply()) return;
    var tries = 0;
    var t = setInterval(function(){
      tries++;
      if(apply() || tries > 40) clearInterval(t);
    }, 20);
  }catch(e){}
})();
""".trimIndent().replace("__CS_CSS__", jsQuote(YOUTUBE_AD_CSS))

    /** 자바스크립트 글자 상수로 안전하게 감싸기(줄바꿈·따옴표·역슬래시). */
    private fun jsQuote(text: String): String =
        "'" + text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'"

    /**
     * YouTube (v1.3.0 → v1.4.0): hide the ad slots, skip video ads automatically, and keep the
     * player running when the screen goes away.
     *
     * The request side lives in [AdBlocker.isYouTubeAd]; this script only handles what the
     * player draws and does on the page. Neither touches /youtubei/v1/player or
     * googlevideo.com, so the video itself still loads and plays.
     *
     * v2.2.3 (요구사항 2): 광고를 미리 지우는 [YOUTUBE_AD_HOOK] 이 먼저 문을 잠급니다. 이 스크립트의
     * ad-showing · `.ytp-ad-skip-button` 건너뛰기는 **이중 방어(폴백)** 로 그대로 남깁니다.
     *
     * 배경 재생은 두 겹으로 지킵니다. (1) 유튜브에 페이지가 "보이는 중"이라고 알려 주는
     * 속성(hidden/visibilityState)과, 그것을 바꾸는 이벤트(visibilitychange/blur/pagehide)를
     * 막고, (2) 그래도 플레이어가 스스로 멈추면 진짜로 숨겨진 동안에만 다시 재생합니다.
     * 사용자가 직접 멈춘 것은 8초 동안 건드리지 않습니다.
     */
    fun youtube(backgroundPlay: Boolean = true, ads: Boolean = true): String = YOUTUBE
        .replace("__CS_BG_DEFAULT__", if (backgroundPlay) "true" else "false")
        .replace("__CS_YT_AD_ON__", if (ads) "true" else "false")
        .replace(
            "__CS_YT_HIDE__",
            jsArray(YOUTUBE_AD_HIDE_SELECTORS + YOUTUBE_AD_HIDE_EXTRA)
        )

    /** 글자 목록을 자바스크립트 배열로. */
    private fun jsArray(items: List<String>): String =
        items.joinToString(prefix = "[", postfix = "]", separator = ", ") { jsQuote(it) }

    /**
     * [YOUTUBE] 스크립트에만 있던 숨김 선택자 (v2.2.4). 유튜브 데스크톱 목록·배너용입니다.
     * 첫 페인트 전 CSS([YOUTUBE_AD_HIDE_SELECTORS])와 합쳐 씁니다.
     */
    private val YOUTUBE_AD_HIDE_EXTRA = listOf(
        "ytd-banner-promo-renderer",
        "ytd-statement-banner-renderer",
        "ytd-search-pyv-renderer",
        "ytd-companion-slot-renderer",
        "ytd-engagement-panel-section-list-renderer[target-id='engagement-panel-ads']",
        "#panels ytd-ad-slot-renderer"
    )

    /** 배경 재생 스위치를 페이지 이동 없이 바로 켜고 끕니다. */
    fun bgToggle(on: Boolean): String {
        val value = if (on) "true" else "false"
        return "try{if(window.__csBg){window.__csBg.on=" + value +
            "; if(!" + value + "){window.__csBg.since=0; window.__csBg.userPause=0;}}}catch(e){}"
    }

    /**
     * v2.3.4 (사용자 제보): 유튜브에서만 작은 창(PiP)이 잘 안 되던 문제.
     *
     * 유튜브 모바일은 작은 창으로 바뀌며 `document.visibilityState` 가 `hidden` 이 되면 자체
     * 스크립트로 `<video>` 를 멈추거나 전체화면을 풀어 버립니다. 작은 창으로 들어가는 순간
     * 배경 재생 잠금을 다시 켜고(`bgToggle(true)`), 그런데도 멈춰 있으면 한 번 재생을 밀어 줍니다.
     * 사용자가 직접 멈춰 둔 영상인지는 앱이 [PIP_PLAYING] 으로 먼저 확인하므로, 여기서는
     * "작은 창 때문에 멈춘" 경우만 되살립니다.
     */
    val PIP_RESUME = "(function(){try{" +
        "if(window.__csBg){window.__csBg.on=true;window.__csBg.since=0;}" +
        // v2.3.5: 재생기가 같은 출처 iframe 안에 있는 사이트도 있고, PiP 진입 중에 <video> 가
        // 생기는 경우도 있어 없으면 iframe 안까지 찾습니다.
        "function pick(d){var v=null;try{v=d.querySelector('video');}catch(e){v=null;}" +
        "if(v)return v;" +
        "try{var fr=d.querySelectorAll('iframe,frame');" +
        "for(var i=0;i<fr.length&&i<8;i++){var dd=null;try{dd=fr[i].contentDocument;}catch(e){dd=null;}" +
        "if(dd){v=pick(dd);if(v)return v;}}}catch(e){}" +
        "return null;}" +
        "var v=pick(document);" +
        "if(!v)return '';" +
        "if(v.paused&&!v.ended){var p=v.play();if(p&&p.catch)p.catch(function(){});}" +
        "return v.paused?'p':'P';}catch(e){return '';}})();"

    /**
     * v2.3.5 (사용자 지시 1-1): **문서가 시작되는 순간**부터 유튜브의 `hidden`·`visibilityState`
     * 방어를 걸어 둡니다.
     *
     * v2.3.4 까지는 [YOUTUBE] 스크립트가 페이지 로딩이 끝난 뒤에야 잠금을 걸었습니다. 그 사이
     * (또는 유튜브가 먼저 스크립트를 돌린 순간)에 `visibilityState` 가 `hidden` 이 되면 유튜브가
     * 스스로 영상을 멈춰, 작은 창(PiP)에 들어가자마자 화면이 멈춰 섰습니다.
     *
     * 이 스크립트는 **탭에 문서 시작 스크립트로 걸어 두고**, 유튜브 문서에서만 실제로 동작합니다.
     * 잠금은 [pipVisibility] 로 켜고 끕니다(`window.__csPipLock`). 잠금이 꺼져 있으면 진짜
     * `document.hidden` 값을 그대로 돌려주므로, 평소 유튜브 사용에는 아무 영향이 없습니다.
     * 뒤에 들어오는 [YOUTUBE] 스크립트도 이 잠금을 함께 봅니다(속성 getter 를 다시 정의하며
     * 앞의 것을 덮어쓰기 때문입니다).
     */
    val YOUTUBE_VISIBLE_LOCK: String = """
(function(){
  try{
    var h = '';
    try{ h = (location.hostname || '').toLowerCase(); }catch(e){ h = ''; }
    if(!(/(^|\.)youtube\.com$/.test(h) || /(^|\.)youtube-nocookie\.com$/.test(h))) return;
    if(window.__csVisLockReady) return;
    window.__csVisLockReady = true;
    var lock = {on: false};
    window.__csPipLock = lock;
    var realDesc = null;
    try{ realDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden'); }catch(e){}
    if(!realDesc){ try{ realDesc = Object.getOwnPropertyDescriptor(document, 'hidden'); }catch(e){} }
    function hiddenNow(){
      try{ if(realDesc && realDesc.get) return !!realDesc.get.call(document); }catch(e){}
      return false;
    }
    function define(name, flag){
      var get = function(){
        if(lock.on) return flag ? false : 'visible';
        var rh = hiddenNow();
        return flag ? rh : (rh ? 'hidden' : 'visible');
      };
      try{ Object.defineProperty(document, name, {configurable: true, get: get}); }catch(e){}
      try{ Object.defineProperty(Document.prototype, name, {configurable: true, get: get}); }catch(e){}
    }
    define('hidden', true);
    define('visibilityState', false);
    define('webkitHidden', true);
    define('webkitVisibilityState', false);
    // 작은 창(PiP)·배경 재생 동안에는 유튜브에 "아직 보이는 중"이라고만 알려 주고,
    // 화면이 사라졌다는 사건(visibilitychange·pagehide·blur·freeze)은 전달하지 않습니다.
    function mute(type){
      var fn = function(e){
        if(!lock.on) return;
        try{ e.stopImmediatePropagation(); }catch(t){}
      };
      try{ document.addEventListener(type, fn, true); }catch(e){}
      try{ window.addEventListener(type, fn, true); }catch(e){}
    }
    mute('visibilitychange');
    mute('webkitvisibilitychange');
    mute('pagehide');
    mute('freeze');
    mute('blur');
  }catch(e){}
})();
""".trimIndent()

    /**
     * [YOUTUBE_VISIBLE_LOCK] 의 잠금을 켜고 끕니다 (v2.3.5).
     * PiP 에 들어갈 때 켜고, 나올 때 사용자의 배경 재생 설정으로 되돌립니다.
     */
    fun pipVisibility(on: Boolean): String {
        val value = if (on) "true" else "false"
        return "try{if(!window.__csPipLock){window.__csPipLock={on:false};}" +
            "window.__csPipLock.on=" + value + ";}catch(e){}"
    }

    val YOUTUBE = """
(function(){
  try{
    if(window.__csYtReady || window.__csYtBooted) return;
    window.__csYtReady = true;
    // v2.3.1 (요구사항 2): 첫 진입 때 onPageStarted 에서 먼저 켠 감시(onPageFinished 와 겹침)를
    // 한 번만 돌리기 위한 두 번째 잠금장치입니다.
    window.__csYtBooted = true;

    var HIDE = __CS_YT_HIDE__;
    // v2.3.3: 유튜브 광고 차단 스위치가 꺼져 있으면 광고 숨김 CSS·건너뛰기를 하지 않습니다.
    // (배경 재생 잠금은 그대로 두어, 광고를 보면서도 화면을 꺼도 소리가 이어집니다.)
    var ADON = __CS_YT_AD_ON__;

    function addCss(){
      try{
        if(!ADON) return;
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
        if(!ADON) return;
        if(!adShowing()){ unmute(); return; }
        var v = q('video');
        // v2.3.4 (사용자 지시): 광고를 끝으로 밀어 넘기던 seek·강제 재생을 걷어 냈습니다.
        // 그 방식은 광고 첫 화면이 1~2초 멈춰 선 채로 보이다가 넘어가는 원인이었습니다.
        // 문서 시작(0ms)에서 광고 정보를 지우므로 대부분은 애초에 광고가 붙지 않고,
        // 혹시 붙은 광고는 소리만 끄고 [건너뛰기] 단추를 눌러 넘깁니다(정지 화면 없음).
        if(v){
          if(!v.muted){ try{ v.muted = true; mutedByUs = true; }catch(e){} }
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

    // v2.3.5: 작은 창(PiP) 동안에는 문서 시작 스크립트([YOUTUBE_VISIBLE_LOCK])가 건 잠금도 함께 봅니다.
    function pipLocked(){
      try{ return !!(window.__csPipLock && window.__csPipLock.on); }catch(e){ return false; }
    }

    function lock(name){
      var get = function(){
        var isFlag = (name === 'hidden' || name === 'webkitHidden');
        if(bg.on || pipLocked()) return isFlag ? false : 'visible';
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
        if(!bg.on && !pipLocked()) return;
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
        if(!bg.on && !pipLocked()) return;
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

    // ------------------------------------------------------------------ v2.3.0 (유튜브 대기열)

    /**
     * 유튜브 대기열 — 페이지 쪽 절반 (v2.3.0, 요구사항 1·2).
     *
     * 두 가지 일을 합니다.
     *  1) **영상이 끝났다**고 앱에 알립니다. 지금 재생 중인 `<video>` 에 `ended` 를 걸고,
     *     같은 영상에 대해 두 번 알리지 않습니다(광고가 끝난 것은 제외).
     *     유튜브는 한 페이지 안에서 영상만 바꾸는 경우가 많아, 1초마다 `<video>` 가 바뀌었는지
     *     보고 새 요소에 다시 걸어 줍니다.
     *  2) **길게 누르기 메뉴**를 대기열 쪽으로 넘깁니다. [PEEK] 이 0.5초를 채웠을 때
     *     `window.__csYtQueue.menu(url, title)` 을 불러 보고, true 를 돌려주면 미리보기 대신
     *     앱이 "다음 순서로 재생 / 마지막으로 재생" 창을 띄웁니다. 유튜브 영상 링크가
     *     아니면 false 를 돌려주어 예전처럼 미리보기가 뜹니다.
     */
    val YOUTUBE_QUEUE = """
(function(){
  try{
    if(window.__csYtQueueReady) return;
    window.__csYtQueueReady = true;

    function call3(name, a, b, c){
      try{ if(window.CS && window.CS[name]) window.CS[name](a, b, c); }catch(e){}
    }

    // 지금 페이지의 영상 ID (재생·쇼츠·라이브). 없으면 빈 글자.
    function pageVideoId(){
      try{
        var m = /[?&]v=([A-Za-z0-9_-]{6,20})/.exec(location.search || '');
        if(m) return m[1];
        m = /\/(?:shorts|live|embed)\/([A-Za-z0-9_-]{6,20})/.exec(location.pathname || '');
        if(m) return m[1];
      }catch(e){}
      return '';
    }

    function adShowing(){
      try{
        var p = document.querySelector('.html5-video-player');
        if(!p || !p.classList) return false;
        return p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');
      }catch(e){ return false; }
    }

    // v2.3.3: 유튜브 카드(추천·검색 목록)에서 영상 링크를 찾습니다.
    // 모바일 유튜브(m.youtube.com)는 제목 글자가 <a href="/watch?..."> **바깥**(형제 요소)에
    // 있는 경우가 많아, 예전처럼 누른 요소의 조상만 훑으면 링크를 못 찾았습니다.
    // 그래서 카드 상자까지 올라가 그 안의 영상 링크를 함께 찾습니다.
    var CARD_SELECTOR = 'ytm-video-with-context-renderer, ytm-compact-video-renderer,' +
      'ytm-rich-item-renderer, ytm-video-card-renderer, yt-lockup-view-model,' +
      'ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer,' +
      'ytd-grid-video-renderer';

    function isWatchHref(h){
      return /(?:youtube\.com\/(?:watch\?|shorts\/|live\/|embed\/)|youtu\.be\/)/i.test(h || '');
    }

    /**
     * 누른 요소에서 영상 링크(<a>)를 찾습니다. 자기 자신·조상 → 카드 상자 순서.
     * v2.3.3: PEEK(꾹 누르기 미리보기)도 이 함수를 씁니다.
     */
    function anchorOf(el){
      try{
        var a = el;
        while(a && a.tagName){
          if(a.tagName === 'A' && isWatchHref(a.getAttribute('href') || '')) return a;
          a = a.parentElement;
        }
        var card = (el && el.closest) ? el.closest(CARD_SELECTOR) : null;
        if(card){
          var links = card.querySelectorAll('a[href*="/watch"], a[href*="/shorts/"]');
          for(var i = 0; i < links.length; i++){ if(isWatchHref(links[i].getAttribute('href'))) return links[i]; }
        }
      }catch(e){}
      return null;
    }

    // 마지막으로 손가락이 닿은 곳 (앱의 길게 누르기에서 이 자리를 씁니다).
    try{
      document.addEventListener('touchstart', function(e){
        var t = e.touches && e.touches[0];
        if(t) window.__csLastTouch = {x: t.clientX, y: t.clientY};
      }, {passive: true, capture: true});
    }catch(e){}

    // 카드에서 글자 선택 도구가 먼저 뜨면 대기열 메뉴가 가려집니다. 카드 안 글자는 선택하지 않습니다.
    try{
      var qCss = document.getElementById('__cs_ytq_css');
      if(!qCss){
        qCss = document.createElement('style');
        qCss.id = '__cs_ytq_css';
        qCss.appendChild(document.createTextNode(
          CARD_SELECTOR + '{-webkit-user-select:none !important;user-select:none !important;' +
          '-webkit-touch-callout:none !important;}'));
        (document.head || document.documentElement).appendChild(qCss);
      }
    }catch(e){}

    var bound = null;      // ended 를 건 <video> 요소
    var reported = '';     // 이미 알린 영상 ID (한 영상에 한 번만)

    function bind(){
      var v = document.querySelector('video');
      if(!v || v === bound) return;
      bound = v;
      reported = '';
      v.addEventListener('ended', function(){
        try{
          if(adShowing()) return;
          var id = pageVideoId();
          var key = id || 'x';
          if(reported === key) return;
          reported = key;
          var t = '';
          try{ t = (document.title || '').slice(0, 120); }catch(e){}
          call3('ytEnded', id, t, location.href || '');
        }catch(e){}
      });
      // 같은 영상을 처음부터 다시 틀면(맨 앞으로 돌아가 재생) 다시 알릴 수 있게 풀어 둡니다.
      v.addEventListener('playing', function(){
        try{ if(v.currentTime < 1) reported = ''; }catch(e){}
      });
    }

    window.__csYtQueue = {
      wants: function(u){
        try{ return /(?:youtube\.com\/(?:watch\?|shorts\/|live\/|embed\/)|youtu\.be\/)/i.test(u || ''); }
        catch(e){ return false; }
      },
      menu: function(u, title){
        try{
          if(!window.__csYtQueue.wants(u)) return false;
          var t = title || '';
          if(!t){ try{ t = (document.title || '').slice(0, 120); }catch(e){} }
          call3('ytQueueMenu', u, t, location.href || '');
          return true;
        }catch(e){ return false; }
      },
      anchorOf: anchorOf,
      /** v2.3.3: 누른 요소(카드)에서 영상 링크를 찾아 대기열 메뉴를 엽니다. */
      menuAt: function(el){
        try{
          var a = anchorOf(el);
          if(!a) return false;
          var u = a.href || a.getAttribute('href') || '';
          if(!u) return false;
          var card = (el && el.closest) ? el.closest(CARD_SELECTOR) : null;
          var label = (a.getAttribute('aria-label') || a.getAttribute('data-title') ||
            (card ? card.textContent : '') || a.textContent || '')
            .replace(/\s+/g, ' ').replace(/^\s+|\s+$/g, '').slice(0, 120);
          return window.__csYtQueue.menu(u, label);
        }catch(e){ return false; }
      },
      /** v2.3.3: 앱의 길게 누르기에서 부릅니다 — 마지막 손가락 자리의 영상 카드로 메뉴를 엽니다. */
      longPress: function(){
        try{
          var t = window.__csLastTouch;
          var el = t ? document.elementFromPoint(t.x, t.y) : null;
          if(!el) return false;
          var card = (el.closest) ? el.closest(CARD_SELECTOR) : null;
          return window.__csYtQueue.menuAt(card || el);
        }catch(e){ return false; }
      }
    };

    // v2.3.3: 카드를 마우스로 길게 누르면(데스크톱 UA) 브라우저 기본 메뉴 대신 대기열 메뉴를 엽니다.
    try{
      document.addEventListener('contextmenu', function(e){
        try{
          var el = e.target;
          var card = (el && el.closest) ? el.closest(CARD_SELECTOR) : null;
          if(!card) return;
          if(e.preventDefault) e.preventDefault();
          window.__csYtQueue.menuAt(card);
        }catch(t){}
      }, true);
    }catch(e){}

    bind();
    setInterval(function(){ try{ bind(); }catch(e){} }, 1000);
  }catch(e){}
})();
""".trimIndent()

    /**
     * v2.3.3: 앱(WebView)의 길게 누르기에서 부릅니다.
     * 마지막으로 손가락이 닿은 자리의 유튜브 영상 카드를 찾아 대기열 메뉴를 엽니다.
     * 열었으면 `'Y'`, 아니면 `'N'`.
     */
    val YT_QUEUE_LONG_PRESS = "(function(){try{return (window.__csYtQueue&&window.__csYtQueue.longPress&&window.__csYtQueue.longPress())?'Y':'N';}catch(e){return 'N';}})();"

    /**
     * 대기열이 넘긴 새 영상을 이어서 재생하고, **음소거를 풉니다** (v2.3.0 → v2.3.1).
     *
     * WebView 는 `mediaPlaybackRequiresUserGesture = false` 라 손가락 없이도 재생할 수 있지만,
     * 유튜브는 자기 플레이어를 따로 세워 두므로 한 번 더 밀어 줍니다. 광고가 나오는 동안은
     * 건드리지 않고(광고 스킵 스크립트가 맡습니다), 16초까지만 시도합니다.
     *
     * ## v2.3.1: 대기열로 넘어간 영상이 음소거된 채 시작되던 문제
     *
     * 유튜브는 자동재생 정책 때문에 새 영상을 `video.muted = true` 로 틀고 "음소거 해제" 배너를
     * 띄웁니다. v2.3.0 스크립트는 `!v.paused && !v.ended` 이면 바로 끝나, 음소거된 채로 재생만
     * 시작되면 손을 놓았습니다. 이제는
     *  1) 재생 중이어도 `v.muted === false` 가 확인될 때까지 계속 확인하고,
     *  2) `v.muted = false`(+ `volume` 이 0 이면 1.0)로 직접 풀며,
     *  3) 유튜브가 띄운 "음소거 해제" 버튼/배너(`.ytp-unmute` 등)를 눌러 배너도 없앨니다.
     * 이미 소리가 나는 상태의 "음소거" 버튼은 누르지 않고, 사용자가 화면을 건드린 뒤에는
     * 손을 떼어(사용자가 일부러 음소거한 것을 되돌리지 않도록) 합니다.
     */
    val YT_AUTOPLAY = """
(function(){
  try{
    var tries = 0;
    var userTouched = false;
    function touched(){ userTouched = true; }
    try{
      document.addEventListener('pointerdown', touched, true);
      document.addEventListener('keydown', touched, true);
    }catch(e){}
    function adShowing(){
      try{
        var p = document.querySelector('.html5-video-player');
        if(!p || !p.classList) return false;
        return p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');
      }catch(e){ return false; }
    }
    /** 유튜브가 띄운 '음소거 해제' 버튼·배너만 찾습니다(이미 소리가 나면 건드리지 않음). */
    function unmuteControl(v){
      try{
        var muted = !!(v && v.muted);
        var selector = '.ytp-unmute, .ytp-unmute-box .ytp-unmute, .ytp-large-play-button.ytp-unmute,' +
          'button[aria-label*="Tap to unmute"], button[aria-label*="Unmute"],' +
          'button[aria-label*="음소거 해제"], button[aria-label*="음소거를 해제"],' +
          '.ytm-mute-button[aria-pressed="true"]';
        var list = document.querySelectorAll(selector);
        for(var i = 0; i < list.length; i++){
          var b = list[i];
          var explicit = !!(b.classList && b.classList.contains('ytp-unmute'));
          if(!explicit && !muted) continue;   // 소리가 나는데 '음소거' 버튼이면 누르지 않습니다.
          if(b.offsetParent === null) continue;
          try{ b.click(); return true; }catch(e){}
        }
      }catch(e){}
      return false;
    }
    /** 소리를 풉니다. 소리가 나고 있으면 true. */
    function unmute(v){
      if(!v) return true;
      if(!v.muted) return true;
      if(userTouched) return false;
      try{ v.muted = false; }catch(e){}
      try{ if(v.volume === 0) v.volume = 1.0; }catch(e){}
      unmuteControl(v);
      return v.muted === false;
    }
    function tick(){
      tries++;
      var done = false;
      try{
        var v = document.querySelector('video');
        if(v){
          if(!adShowing()){
            var playing = !v.paused && !v.ended;
            var soundOn = unmute(v);
            if(playing && soundOn) done = true;
            if(!playing){
              var pr = v.play();
              if(pr && pr.catch) pr.catch(function(){});
            }
          }
        }else if(!adShowing()){
          var b = document.querySelector('.ytp-large-play-button, .ytp-play-button');
          if(b){ try{ b.click(); }catch(e){} }
        }
      }catch(e){}
      if(!done && tries < 40) setTimeout(tick, 400);
    }
    tick();
  }catch(e){}
})();
""".trimIndent()

    /**
     * 🔊 읽어 주기용 본문만 뽑기 (v1.3.0 → v1.6.0).
     *
     * 네이트 판(m.pann.nate.com) 같은 커뮤니티 글은 제목 + 본문만 읽어야 하는데, 예전 규칙은
     * article/main 만 찾다가 베스트 글·댓글·추천 목록까지 함께 집어 왔습니다. 이제는
     *  1) 판의 새 화면 구조(`[data-section="TalkArticleBody"]`)와 예전 구조(`#pannContent`,
     *     `#contentArea`, `.posting`, `.view-content` …)를 먼저 찾고,
     *  2) 제목을 따로 뽑아 맨 앞에 붙이며,
     *  3) 댓글·베스트·추천·광고 블록을 지운 뒤 본문만 돌려줍니다.
     * 본문이 없으면 빈 문자열입니다.
     */
    val TTS_EXTRACT = """
window.__csTtsExtract = function(){
  var JUNK = 'script,style,noscript,iframe,nav,header,footer,aside,form,button,input,select,textarea,template,' +
    '[role="navigation"],[role="banner"],[role="contentinfo"],[role="complementary"],[aria-hidden="true"],' +
    '[data-section^="TalkComment"],[data-section^="TalkCategoryBest"],[data-section^="TalkHallOfFame"],' +
    '[data-section^="TalkAdSlot"],[data-section^="TalkPopular"],[data-section^="TalkNewBefl"],' +
    '[data-section^="TalkEmpathyNews"],[data-section^="TalkNewsPlus"],[data-section^="TalkReactionBar"],' +
    '[data-section^="TalkHeader"],[data-section^="TalkServiceLinks"],[data-section^="TalkArticleBody-tags"],' +
    '.ad,.ads,.advert,.advertisement,[class*="advert"],[id*="advert"],[class*="banner"],[class*="share"],' +
    '[class*="related"],[class*="comment"],[id*="comment"],[class*="cmt"],[class*="best"],[class*="recommend"],' +
    '[class*="reply"],[id*="reply"],[class*="recom"],[class*="like-it"],[class*="tag-list"],' +
    '.tag,.tags,.tag_list,.tag-wrap,.tagArea,.keyword,.keywords,.hash_tag,.hashtag,' +
    '[class*="tag"],[class*="keyword"],' +
    '[class*="tag"] a[href*="tag"],[class*="tag"] a[href*="search"],' +
    '[class*="keyword"] a[href*="search"],[id*="tag"] a[href*="search"]';

  function clean(t){
    if(!t) return '';
    return t.replace(/\u00a0/g, ' ').replace(/[ \t]+/g, ' ')
      .replace(/\n{3,}/g, '\n\n').replace(/^\s+|\s+$/g, '');
  }

  /**
   * 본문 끝에 늘어선 "#단어 #단어" 해시태그 줄/토큰을 지웁니다 (v1.7.0).
   * 판 글은 태그가 본문 글자에 섞여 오는 경우가 있어, 글자 자체에서도 걷어 냅니다.
   */
  function stripTags(t){
    if(!t) return '';
    var out = [];
    var lines = t.split('\n');
    for(var i = 0; i < lines.length; i++){
      var line = lines[i].replace(/^\s+|\s+$/g, '');
      if(!line){ out.push(''); continue; }
      var rest = line.replace(/(^|\s)#[^\s#]{1,30}/g, ' ');
      rest = rest.replace(/^\s+|\s+$/g, '');
      // 태그만 있던 줄은 통째로 빼고, 본문에 섞인 태그는 그 토큰만 지웁니다.
      if(!rest) continue;
      out.push(rest);
    }
    return out.join('\n');
  }

  /**
   * 글 끝에 붙은 해시태그(#키워드 …) 덩어리를 잘라 냅니다 (v1.8.0).
   * 판 글은 본문 끝에 "#키워드 #키워드" 가 한 줄로 붙어 오거나, 태그 블록이 따로 오는데
   * 읽어 주기가 그것까지 읽었습니다. 태그 줄이 나오면 거기서 글을 끊고, 마지막 줄 끝에
   * 이어 붙은 태그 토큰도 잘라 냅니다.
   */
  function cutTailTags(t){
    if(!t) return '';
    var lines = t.split('\n');
    for(var i = 1; i < lines.length; i++){
      var line = lines[i].replace(/^\s+|\s+$/g, '');
      if(/^#[^\s#]{1,30}(\s+#[^\s#]{1,30})*$/.test(line)){
        lines = lines.slice(0, i);
        break;
      }
    }
    while(lines.length){
      var last = lines[lines.length - 1].replace(/^\s+|\s+$/g, '');
      if(!last || /^#[^\s#]{1,30}(\s+#[^\s#]{1,30})*$/.test(last)){
        lines.pop();
        continue;
      }
      break;
    }
    if(lines.length){
      var tail = lines[lines.length - 1];
      var cut = tail.replace(/(\s+#[^\s#]{1,30})+\s*$/, '');
      if(cut !== tail) lines[lines.length - 1] = cut.replace(/\s+$/, '');
    }
    return lines.join('\n').replace(/\s+$/, '');
  }

  function textOf(el){
    if(!el) return '';
    try{
      var clone = el.cloneNode(true);
      var junk = clone.querySelectorAll(JUNK);
      for(var i = 0; i < junk.length; i++){
        try{ junk[i].parentNode.removeChild(junk[i]); }catch(e){}
      }
      return clean(clone.innerText || clone.textContent || '');
    }catch(e){ return ''; }
  }

  var TITLES = ['header#talk-article h1', '[data-section="TalkArticleHead"] h1',
    '.post-title', '.post_title', '.view_title', '.view-title', '#pannTitle',
    '.article-title', '.article_title', 'h1.tit', '#title', '.title', 'h1'];
  function titleOf(){
    for(var i = 0; i < TITLES.length; i++){
      var list = document.querySelectorAll(TITLES[i]);
      for(var j = 0; j < list.length && j < 4; j++){
        var t = clean(list[j].innerText || list[j].textContent || '');
        if(t && t.length >= 4 && t.length <= 200) return t;
      }
    }
    return '';
  }

  var BODIES = ['[data-section="TalkArticleBody-blocks"]', '[data-section="TalkArticleBody"]',
    '#pannContent', '.pann-content', '#contentArea', '#contents .posting', '.posting',
    '.view-content', '.view_content', '.article_view', '.article-view', '.article-body',
    '.post-content', '.entry-content', '.article-content', '.post-body',
    'article', 'main', '[role="main"]', '[itemprop="articleBody"]', '#articleBody', '#content', '.content'];

  // 앞의 DEDICATED 개는 "이 사이트의 본문"이라고 이름 붙은 자리입니다. 여기서 글을 찾으면
  // 그 글이 짧아도 다른 곳(article·p 전체)으로 내려가지 않습니다 (v1.8.0).
  // v1.7.0 까지는 400자 미만이면 페이지 전체 <p> 를 모아, 판의 짧은 글(예: 62자)에서
  // #키워드 태그·추천 목록까지 읽었습니다.
  var DEDICATED = 15;
  var best = '';
  var dedicatedHit = false;
  for(var s = 0; s < BODIES.length; s++){
    var list = document.querySelectorAll(BODIES[s]);
    var local = '';
    for(var i = 0; i < list.length && i < 6; i++){
      var t = textOf(list[i]);
      if(t.length > local.length) local = t;
    }
    if(s < DEDICATED){
      if(local.length >= 10){
        best = local;
        dedicatedHit = true;
        break;
      }
      continue;
    }
    if(local.length > best.length) best = local;
    // 판처럼 확실한 본문을 찾았으면 그 아래 규칙은 볼 필요가 없습니다.
    if(best.length >= 120) break;
  }

  if(!dedicatedHit && best.length < 400){
    var ps = document.querySelectorAll('p');
    var parts = [], total = 0;
    for(var p = 0; p < ps.length && p < 900 && total < 12000; p++){
      var pt = textOf(ps[p]);
      if(pt.length < 20) continue;
      var up = ps[p].parentElement, depth = 0, skip = false;
      while(up && depth < 8){
        var tag = (up.tagName || '').toUpperCase();
        var role = up.getAttribute ? (up.getAttribute('role') || '') : '';
        var section = up.getAttribute ? (up.getAttribute('data-section') || '') : '';
        if(tag === 'NAV' || tag === 'FOOTER' || tag === 'ASIDE' || tag === 'HEADER' ||
           role === 'navigation' || role === 'complementary' ||
           section.indexOf('TalkComment') === 0 || section.indexOf('TalkCategoryBest') === 0){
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

  if(!best || best.length < 30) return '';
  best = cutTailTags(stripTags(best));
  if(best.length < 10) return '';
  var title = titleOf();
  if(title && best.indexOf(title) !== 0) best = title + '\n' + best;
  return best.slice(0, 14000);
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
    // ------------------------------------------------------------------ v1.6.0

    /**
     * 페이지에 스타일 한 장을 걸거나(빈 문자열이면) 걷어 냅니다 (v1.6.0).
     * 글꼴·tvmon1 광고 숨김처럼 "CSS 만 넣으면 되는" 일에 같이 씁니다.
     */
    fun applyStyle(id: String, quotedCss: String): String {
        return "(function(){try{var css=" + quotedCss + ";var id='" + id + "';" +
            "var st=document.getElementById(id);" +
            "if(!css){if(st&&st.parentNode)st.parentNode.removeChild(st);return;}" +
            "if(!st){st=document.createElement('style');st.id=id;" +
            "(document.head||document.documentElement).appendChild(st);}" +
            "if(st.textContent!==css)st.textContent=css;}catch(e){}})();"
    }

    /**
     * 고른 글꼴을 웹페이지 본문에 입힙니다 (v1.6.0).
     *
     * 사이트 아이콘 글꼴(XEIcon 의 xi-*, FontAwesome 의 fa-*, Material Icons)과 코드 블록은
     * 빼 둡니다. 이걸 빼지 않으면 아이콘이 네모(□)로 바뀝니다.
     */
    fun fontCss(fontUrl: String): String {
        if (fontUrl.isBlank()) return ""
        // v1.7.0: .otf 글꼴(프리텐다드)은 opentype 으로 알려 줘야 브라우저가 읽습니다.
        val format = if (fontUrl.contains(".otf")) "opentype" else "truetype"
        return "@font-face{font-family:'JiniFont';src:url('" + fontUrl + "') format('" + format + "');" +
            "font-display:swap}" +
            "body,body *:not(i):not(em):not(code):not(pre):not(kbd):not(svg):not(svg *):not([class*=\"xi-\"])" +
            ":not([class*=\"fa-\"]):not([class*=\"fa_\"]):not([class*=\"icon\"]):not([class*=\"glyph\"])" +
            ":not(.material-icons):not(.material-symbols-outlined):not(.material-symbols-rounded)" +
            ":not(.material-symbols-sharp){font-family:'JiniFont',-apple-system,'Malgun Gothic',sans-serif !important}"
    }

    /**
     * tvmon1.com 광고 배너만 숨깁니다 (v1.6.0).
     * 영상 재생 영역(video / embed / .bunny-video)은 건드리지 않습니다.
     */
    fun tvmonCss(): String {
        return ".banner_wrap,.banner_wrap2,.row-banner,#single-banner-container," +
            "#fixed-banner-container-1,#fixed-banner-container-2,#fixed-banner-container-3" +
            "{display:none !important;height:0 !important;overflow:hidden !important}"
    }

    /** 취침 타이머가 0이 되었을 때: 화면의 모든 영상·소리를 멈춥니다 (v1.6.0). */
    val PAUSE_MEDIA = "(function(){try{var n=0,l=document.querySelectorAll('video,audio');" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused){l[i].pause();n++;}}catch(e){}}return n;}" +
        "catch(e){return 0;}})();"

    /**
     * 접근할 수 있는 모든 `<video>` 를 모으는 JS 조각 (v2.1.4).
     *
     * 드라마·영상 사이트는 재생기를 **같은 사이트의 iframe 안**에 두기도 하고, 플레이어 UI 를
     * **shadowRoot** 로 감싸기도 해서 `document.querySelector('video')` 만으로는 영상을 찾지
     * 못했습니다(그래서 전체 화면에서 PiP·오프닝 건너뛰기가 동작하지 않았습니다).
     * 이 함수는 지금 문서 → iframe(같은 출처) 문서 → shadowRoot 순서로 최대 4단계까지 훑고,
     * 영상이 하나도 없는 문서에서만 shadowRoot 를 찾습니다. cross-origin iframe 은
     * `contentDocument` 가 null 이라 조용히 건너뜁니다.
     */
    private const val CS_VIDEOS_JS = "function csVideos(){var out=[],docs=[],roots=[];" +
        "function add(v){for(var i=0;i<out.length;i++){if(out[i]===v)return;}out.push(v);}" +
        "function scan(root,d){if(!root||d>4||docs.length>40)return;" +
        "var vs=[];try{vs=root.querySelectorAll('video');}catch(e){vs=[];}" +
        "for(var i=0;i<vs.length;i++)add(vs[i]);" +
        "var fr=[];try{fr=root.querySelectorAll('iframe,frame');}catch(e){fr=[];}" +
        "for(var j=0;j<fr.length;j++){var dd=null;try{dd=fr[j].contentDocument;}catch(e){dd=null;}" +
        "if(dd&&docs.indexOf(dd)<0){docs.push(dd);scan(dd,d+1);}}" +
        "if(vs.length)return;" +
        "var all=[];try{all=root.querySelectorAll('*');}catch(e){all=[];}" +
        "var n=all.length>3000?3000:all.length;" +
        "for(var k=0;k<n;k++){var sr=null;try{sr=all[k].shadowRoot;}catch(e){sr=null;}" +
        "if(sr&&roots.indexOf(sr)<0){roots.push(sr);scan(sr,d+1);}}}" +
        "scan(document,0);return out;}"

    /**
     * v2.3.3: 페이지 안에서 `<video>` 가 **실제로 재생 중인지** (작은 창 PiP 진입 판단).
     * 재생 중이면 `'P'`, 아니면 빈 문자열. 작은 미리보기·배너 영상으로 홈을 누를 때마다
     * 작은 창이 뜨지 않도록 화면에 충분히 크게 보이는 영상만 봅니다.
     */
    val PIP_PLAYING = "(function(){try{" + CS_VIDEOS_JS +
        "var l=csVideos();for(var i=0;i<l.length;i++){try{var v=l[i];" +
        "if(v.paused||v.ended||v.currentTime<=0.2)continue;" +
        "if((v.clientWidth||0)<200||(v.clientHeight||0)<110)continue;" +
        "return 'P';}catch(e){}}" +
        "return '';}catch(e){return '';}})();"

    /** 전체 화면 영상의 실제 비율(가로x세로). 꽉 찬 화면·PiP 비율을 계산할 때 씁니다. */
    val VIDEO_ASPECT = "(function(){try{" + CS_VIDEOS_JS +
        "var l=csVideos();if(!l.length)return '';var v=l[0];" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused&&l[i].videoWidth>0){v=l[i];break;}}" +
        "catch(e){}}" +
        "if(v&&v.videoWidth>0&&v.videoHeight>0)return v.videoWidth+'x'+v.videoHeight;return '';}" +
        "catch(e){return '';}})();"


    /** 동영상이 화면을 꽉 채우도록 스스로 크기를 줄였는지 되돌릴 때 쓰는 호출. */
    val RESET_VIDEO_STYLE = "(function(){try{var l=document.querySelectorAll('video');" +
        "for(var i=0;i<l.length;i++){var v=l[i];v.style.removeProperty('object-fit');" +
        "v.style.removeProperty('transform');}return 1;}catch(e){return 0;}})();"

    // ------------------------------------------------------------------ v2.1.3

    /**
     * 전체 화면 영상의 상태 (v2.1.3, 요청 6 / v2.1.4 iframe·shadowRoot 탐색).
     * -> "P:재생초:가로:세로" (재생 중이면 P, 멈춤이면 p). 영상이 없으면 빈 문자열.
     * cross-origin iframe 안의 영상처럼 읽을 수 없으면 빈 문자열을 돌려줍니다.
     */
    val FULLSCREEN_VIDEO_STATE = "(function(){try{" + CS_VIDEOS_JS +
        "var l=csVideos();if(!l.length)return '';var v=null;" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused&&!l[i].ended){v=l[i];break;}}catch(e){}}" +
        "if(!v){for(var j=0;j<l.length;j++){try{if(l[j].currentTime>0){v=l[j];break;}}catch(e){}}}" +
        "if(!v)v=l[0];" +
        "return (v.paused||v.ended?'p':'P')+':'+Math.floor(v.currentTime||0)+':'+" +
        "(v.videoWidth||0)+':'+(v.videoHeight||0);}catch(e){return '';}})();"

    /**
     * 오프닝 건너뛰기: 지금 영상을 40초 앞으로 (v2.1.3, 요청 6 / v2.1.4 iframe·shadowRoot 탐색).
     * 옮겼으면 옮긴 위치(초)를, 영상을 못 찾았으면 빈 문자열을 돌려줍니다.
     * (앱은 빈 문자열이면 방향키·빨리감기 키를 사이트에 보내는 쪽으로 넘어갑니다.)
     */
    val SKIP_OPENING_40 = "(function(){try{" + CS_VIDEOS_JS +
        "var l=csVideos();if(!l.length)return '';var v=null;" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused&&!l[i].ended){v=l[i];break;}}catch(e){}}" +
        "if(!v){for(var j=0;j<l.length;j++){try{if(l[j].currentTime>0){v=l[j];break;}}catch(e){}}}" +
        "if(!v)v=l[0];" +
        "var cur=v.currentTime||0;" +
        "var end=(isFinite(v.duration)&&v.duration>0)?v.duration:(cur+40);" +
        "var t=Math.max(0,Math.min(cur+40,end-0.5));" +
        "v.currentTime=t;return String(Math.floor(t));}catch(e){return '';}})();"

    // ------------------------------------------------------------------ v2.2.2 돌림·두 번 톡

    /**
     * 지금 영상을 [seconds] 초 뒤로(음수)/앞으로 옮깁니다 (v2.2.2, 요구사항 2).
     *
     * 웹 전체화면과 재생 창에서 왼쪽/오른쪽을 두 번 톡 했을 때 ±10초로 부릅니다.
     * 옮겼으면 옮긴 위치(초)를, 영상을 못 찾았거나 손델 수 없으면 빈 문자열을 돌려줍니다.
     * (빈 문자열이면 앱이 방향키로 한 번 더 시도합니다.)
     */
    fun seekBySeconds(seconds: Int): String = "(function(){try{" + CS_VIDEOS_JS +
        "var l=csVideos();if(!l.length)return '';var v=null;" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused&&!l[i].ended){v=l[i];break;}}catch(e){}}" +
        "if(!v){for(var j=0;j<l.length;j++){try{if(l[j].currentTime>0){v=l[j];break;}}catch(e){}}}" +
        "if(!v)v=l[0];" +
        "var cur=v.currentTime||0;var t=cur+(" + seconds + ");" +
        "var dur=(isFinite(v.duration)&&v.duration>0)?v.duration:0;" +
        "if(t<0)t=0;" +
        "if(dur>0&&t>dur-0.3)t=Math.max(0,dur-0.3);" +
        "try{v.currentTime=t;}catch(e){return '';}" +
        "return String(Math.floor(t));}catch(e){return '';}})();"

    /**
     * 유튜브 광고가 재생 중인지 (v2.3.2, 시네마 모드 수정 3).
     * `.html5-video-player` 에 `ad-showing`/`ad-interrupting` 이 붙어 있으면 광고입니다.
     */
    const val CS_AD_JS = "function csAdShowing(){try{" +
        "var p=document.querySelector('.html5-video-player');" +
        "if(p&&p.classList&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting')))return true;" +
        "if(document.querySelector('.ad-showing,.ad-interrupting'))return true;" +
        "}catch(e){}return false;}"

    /**
     * v2.3.4 (사용자 지시): 세로 모드 영상 플로팅 바 — 지금 페이지에서 영상이 **실제로 재생 중**인지.
     *
     * 재생 중이면 'P:가로:세로'(영상 크기, v2.3.5), 유튜브 광고가 재생 중이면 'A', 아니면 빈 문자열입니다.
     * 2초마다 부르므로 **가볍게** 작성합니다: 문서와 같은 출처 iframe 안의 `<video>` 만 곧바로 봅니다
     * (shadowRoot 를 전부 훑는 [CS_VIDEOS_JS] 는 무거워서 쓰지 않습니다). cross-origin iframe
     * (tvmon 같은 사이트의 재생기)은 읽을 수 없어 빈 문자열이 되고, 그런 페이지는 앱이
     * StreamProbe·영상 감지로 잡아 둔 스트림(VideoRegistry)으로 대신 판단합니다.
     */
    val PORTRAIT_VIDEO_PLAYING = "(function(){try{" + CS_AD_JS +
        "if(csAdShowing())return 'A';" +
        "var docs=[document];" +
        "try{var fr=document.querySelectorAll('iframe,frame');" +
        "for(var f=0;f<fr.length&&f<20;f++){var d=null;" +
        "try{d=fr[f].contentDocument;}catch(e){d=null;}" +
        "if(d)docs.push(d);}}catch(e){}" +
        "for(var j=0;j<docs.length;j++){try{" +
        "var l=docs[j].querySelectorAll('video');" +
        "for(var i=0;i<l.length;i++){var v=l[i];" +
        "if(v.paused||v.ended||v.currentTime<=0.2)continue;" +
        // 목록·배너에 깔린 작은 미리보기 영상으로 바가 뜨지 않게, 눈에 보이는 크기만 봅니다.
        "if((v.clientWidth||0)<160||(v.clientHeight||0)<90)continue;" +
        // v2.3.5: 작은 창(PiP)의 비율을 맞추려고 영상 크기(videoWidth x videoHeight)도 같이 돌려줍니다.
        "return 'P:'+(v.videoWidth||0)+':'+(v.videoHeight||0);}}catch(e){}}" +
        "return '';}catch(e){return '';}})();"

    /**
     * 시네마 모드(FULL)에서 영상 조상의 스태킹 컨텍스트·클리핑을 풀고 되돌립니다
     * (v2.3.2, 시네마 모드 수정 2).
     *
     * 조상에 `transform`/`overflow:hidden`/`contain` 이 있으면 `position:fixed` 영상이 화면이 아니라
     * 그 조상 상자에 갈힙니다. PiP 때와 같은 방식으로 body/html 직전까지 훑어 풀고, 원래 인라인
     * 스타일은 요소마다 적어 두었다가 [CINEMA_RESTORE] 에서 그대로 되돌립니다.
     * body·html 은 임시로 스크롤을 막고 검게 칠해, 노치·펀치홀 쪽으로 페이지가 비치지 않게 합니다.
     */
    private const val CS_CINEMA_FREE_JS = "function csCinemaFree(v,on){try{" +
        "if(on){var old=window.__jiniCinemaParents||[];" +
        "for(var k=0;k<old.length;k++){try{old[k][0].setAttribute('style',old[k][1]);}catch(e){}}" +
        "var rt=window.__jiniCinemaRoot||[];" +
        "if(!rt.length){rt=window.__jiniCinemaRoot=[];" +
        "var b=document.body,h=document.documentElement;" +
        "rt.push([b,b?b.getAttribute('style')||'':'' ]);" +
        "rt.push([h,h?h.getAttribute('style')||'':'' ]);}" +
        "var arr=[];var p=v?v.parentElement:null;var g=0;" +
        "while(p&&p!==document.body&&p!==document.documentElement&&g<80){g++;" +
        "try{arr.push([p,p.getAttribute('style')||'']);}catch(e){}" +
        "try{var ps=p.style;if(ps){" +
        "ps.setProperty('transform','none','important');" +
        "ps.setProperty('-webkit-transform','none','important');" +
        "ps.setProperty('translate','none','important');" +
        "ps.setProperty('overflow','visible','important');" +
        "ps.setProperty('overflow-x','visible','important');" +
        "ps.setProperty('overflow-y','visible','important');" +
        "ps.setProperty('contain','none','important');" +
        "ps.setProperty('clip-path','none','important');" +
        "ps.setProperty('filter','none','important');" +
        "ps.setProperty('perspective','none','important');" +
        "ps.setProperty('z-index','auto','important');" +
        "ps.setProperty('isolation','auto','important');}}catch(e){}" +
        "p=p.parentElement;}" +
        "window.__jiniCinemaParents=arr;" +
        "try{var b2=document.body,h2=document.documentElement;" +
        "if(b2){b2.style.setProperty('overflow','hidden','important');b2.style.setProperty('background','#000','important');}" +
        "if(h2){h2.style.setProperty('overflow','hidden','important');h2.style.setProperty('background','#000','important');}}catch(e){}" +
        "}else{var a=window.__jiniCinemaParents||[];" +
        "for(var i=0;i<a.length;i++){try{a[i][0].setAttribute('style',a[i][1]);}catch(e){}}" +
        "window.__jiniCinemaParents=[];" +
        "var rr=window.__jiniCinemaRoot||[];" +
        "for(var m=0;m<rr.length;m++){try{if(rr[m][0])rr[m][0].setAttribute('style',rr[m][1]);}catch(e){}}" +
        "window.__jiniCinemaRoot=[];}}catch(e){}}"

    /**
     * 세로 → 가로로 돌렸을 때 재생 중인 영상을 전체화면으로 넣어 달라고 페이지에 청합니다
     * (v2.2.2, 요구사항 5).
     *
     * 재생 중인 `<video>` 를 찾았으면 `'F'`, 없으면 빈 문자열을 돌려줍니다.
     * 페이지가 전체화면을 거절하면(손짓 없이 부른 경우) 앱이 [CINEMA_FILL] 로 영상만 화면에
     * 꽉 차게 보여 주는 쪽으로 내려갑니다.
     */
    val AUTO_FULLSCREEN = "(function(){try{" + CS_VIDEOS_JS +
        "if(csAdShowing())return 'A';" +
        "var l=csVideos();if(!l.length)return '';var v=null;" +
        "for(var i=0;i<l.length;i++){try{if(!l[i].paused&&!l[i].ended&&l[i].currentTime>0){v=l[i];break;}}catch(e){}}" +
        "if(!v)return '';" +
        "window.__jiniCinemaVideo=v;" +
        // v2.3.0 (요구사항 6): 유튜브는 <video> 가 아니라 플레이어 상자에 전체화면을 청해야
        // 컨트롤까지 함께 커집니다. 영상 → 유튜브 플레이어 상자 → 문서 순서로 시도합니다.
        "function fs(el){try{if(!el)return false;" +
        "if(el.requestFullscreen){el.requestFullscreen();return true;}" +
        "if(el.webkitRequestFullscreen){el.webkitRequestFullscreen();return true;}" +
        "}catch(e){}return false;}" +
        "if(fs(v))return 'F';" +
        "var box=null;try{box=document.querySelector('.html5-video-player, ytd-player, .html5-main-video');}catch(e){box=null;}" +
        "if(fs(box))return 'F';" +
        "if(fs(document.documentElement))return 'F';" +
        "return '';}catch(e){return '';}})();"

    /**
     * 페이지가 전체화면을 거절했을 때의 대신 방법 (v2.2.2, 요구사항 5):
     * 재생 중인 영상을 화면에 고정해 꽉 차게 보여 주고, 원래 스타일은 [CINEMA_RESTORE] 로 되돌립니다.
     */
    val CINEMA_FILL = "(function(){try{" + CS_VIDEOS_JS + CS_AD_JS + CS_CINEMA_FREE_JS +
        // v2.3.2 (시네아 모드 수정 3): 광고가 재생 중이면 광고 영상을 시네아 모드로 키우지 않고,
        // 앱이 본 영상이 시작된 뒤 다시 시도합니다.
        "if(csAdShowing())return 'A';" +
        "var v=window.__jiniCinemaVideo||null;" +
        "if(!v){var l=csVideos();for(var i=0;i<l.length;i++){try{if(!l[i].paused&&!l[i].ended&&l[i].currentTime>0){v=l[i];break;}}catch(e){}}}" +
        "if(!v)return '';" +
        "window.__jiniCinemaVideo=v;" +
        "try{window.__jiniCinemaStyle=v.getAttribute('style')||'';}catch(e){window.__jiniCinemaStyle='';}" +
        "try{window.__jiniCinemaControls=(v.controls===true);}catch(e){window.__jiniCinemaControls=false;}" +
        // v2.3.2 (시네아 모드 수정 2): 영상 조상의 transform·overflow·contain 을 풀어야
        // 영상이 조상 상자에 갈히지 않고 화면 전체를 씁니다.
        "csCinemaFree(v,true);" +
        "var s=v.style;" +
        "s.setProperty('position','fixed','important');" +
        "s.setProperty('left','0','important');" +
        "s.setProperty('top','0','important');" +
        "s.setProperty('right','0','important');" +
        "s.setProperty('bottom','0','important');" +
        "s.setProperty('width','100vw','important');" +
        "s.setProperty('height','100vh','important');" +
        "s.setProperty('max-width','none','important');" +
        "s.setProperty('max-height','none','important');" +
        "s.setProperty('margin','0','important');" +
        "s.setProperty('transform','none','important');" +
        "s.setProperty('object-fit','contain','important');" +
        "s.setProperty('background','#000','important');" +
        "s.setProperty('z-index','2147483647','important');" +
        "try{v.controls=true;}catch(e){}" +
        "return 'C';}catch(e){return '';}})();"

    /** [CINEMA_FILL] 로 바꾼 영상·조상 스타일을 원래대로 돌려놓습니다 (v2.2.2 → v2.3.2). */
    val CINEMA_RESTORE = "(function(){try{" + CS_CINEMA_FREE_JS +
        "var v=window.__jiniCinemaVideo;if(!v)return 'R';" +
        "csCinemaFree(v,false);" +
        "var s=window.__jiniCinemaStyle||'';" +
        "try{v.setAttribute('style',s);}catch(e){}" +
        "try{v.controls=(window.__jiniCinemaControls===true);}catch(e){}" +
        "window.__jiniCinemaVideo=null;window.__jiniCinemaStyle='';" +
        "return 'R';}catch(e){return '';}})();"

    // ------------------------------------------------------------------ v2.3.5 (새 PiP · 플로팅 바)

    /**
     * v2.3.5 (사용자 지시 1-2): 작은 창(PiP)에 들어가는 동안 페이지의 **재생 중인 `<video>` 만**
     * 화면 전체로 키우는 CSS.
     *
     * 세로 모드에서 홈으로 나가면 브라우저 화면 전체(유튜브 상단 바·추천 목록·댓글)가 작은 창에
     * 함께 축소되어 영상이 손톱만 해지던 것을 없앱니다. 유튜브는 컨트롤이 들어 있는
     * `.html5-video-player` 상자를, 다른 사이트는 `<video>` 자체를 키웁니다.
     *
     * 클래스만 붙이고 떼므로 [PIP_UNFILL] 로 되돌릴 때 사이트의 원래 스타일을 건드리지 않습니다.
     * 조상에 `transform`·`overflow:hidden` 이 있으면 `position:fixed` 가 그 상자에 갇히므로,
     * 조상에도 `jini-pip-free` 를 붙여 풀어 줍니다.
     */
    private val PIP_FILL_CSS: String = """
.jini-pip-fill{position:fixed !important;inset:0 !important;left:0 !important;top:0 !important;right:0 !important;bottom:0 !important;width:100vw !important;height:100vh !important;min-width:0 !important;min-height:0 !important;max-width:none !important;max-height:none !important;margin:0 !important;padding:0 !important;border:0 !important;transform:none !important;object-fit:contain !important;background:#000 !important;z-index:2147483647 !important;display:block !important;visibility:visible !important;opacity:1 !important;}
.jini-pip-free{transform:none !important;translate:none !important;overflow:visible !important;contain:none !important;clip-path:none !important;filter:none !important;perspective:none !important;}
html.jini-pip-root,body.jini-pip-root{overflow:hidden !important;background:#000 !important;}
""".trimIndent()

    /**
     * v2.3.5 (사용자 지시 1-2): PiP 진입 직전·진입 중에 부릅니다.
     * 재생 중인 영상을 찾아 `jini-pip-fill` 클래스를 붙이고, `F|가로x세로` 를 돌려줍니다.
     * 영상을 찾지 못하면 빈 문자열(그때는 앱이 그냥 PiP 로 들어갑니다).
     */
    val PIP_FILL: String = ("(function(){try{" + CS_VIDEOS_JS +
        "var CSS=__CS_PIP_CSS__;" +
        "function styleIn(d){try{if(!d)return;" +
        "if(d.getElementById&&d.getElementById('__cs_pip_fill'))return;" +
        "var st=d.createElement('style');st.id='__cs_pip_fill';st.type='text/css';" +
        "st.appendChild(d.createTextNode(CSS));" +
        "var root=d.head||d.documentElement;if(root)root.appendChild(st);" +
        "}catch(e){}}" +
        "var l=csVideos();var v=null;" +
        "for(var i=0;i<l.length;i++){try{var c=l[i];" +
        "if(c.paused||c.ended||c.currentTime<=0.2)continue;" +
        "if((c.clientWidth||0)<120&&(c.clientHeight||0)<70)continue;" +
        "v=c;break;}catch(e){}}" +
        "if(!v){for(var j=0;j<l.length;j++){try{var d0=l[j];" +
        "if(!d0.paused&&!d0.ended&&(d0.videoWidth||0)>0){v=d0;break;}}catch(e){}}}" +
        "if(!v)return '';" +
        "var doc=v.ownerDocument||document;" +
        "var els=window.__csPipFillEls;if(!els){els=window.__csPipFillEls=[];}" +
        "var docs=window.__csPipFillDocs;if(!docs){docs=window.__csPipFillDocs=[];}" +
        "function mark(el,cls){try{if(!el||!el.classList)return;" +
        "el.classList.add(cls);els.push(el);}catch(e){}}" +
        "var host='';try{host=(doc.defaultView&&doc.defaultView.location&&" +
        "doc.defaultView.location.hostname||'').toLowerCase();}catch(e){host='';}" +
        "var yt=/(^|\\.)youtube\\.com$/.test(host)||/(^|\\.)youtube-nocookie\\.com$/.test(host);" +
        "var target=v;" +
        "try{var box=yt?doc.querySelector('.html5-video-player'):null;" +
        "if(box&&box.contains&&box.contains(v))target=box;}catch(e){}" +
        // 같은 출처 iframe 안의 영상이면 그 iframe 들도 화면에 꽉 차게 키웁니다.
        "var chain=[doc];var cur=doc;var g=0;" +
        "while(g<5){g++;var fe=null;" +
        "try{fe=cur.defaultView?cur.defaultView.frameElement:null;}catch(e){fe=null;}" +
        "if(!fe)break;mark(fe,'jini-pip-fill');" +
        "try{cur=fe.ownerDocument;}catch(e){break;}if(!cur)break;chain.push(cur);}" +
        "for(var q=0;q<chain.length;q++){var d1=chain[q];styleIn(d1);docs.push(d1);" +
        "try{if(d1.documentElement)mark(d1.documentElement,'jini-pip-root');}catch(e){}" +
        "try{if(d1.body)mark(d1.body,'jini-pip-root');}catch(e){}}" +
        "mark(target,'jini-pip-fill');" +
        "var p=target.parentElement;var n=0;" +
        "while(p&&p!==doc.body&&p!==doc.documentElement&&n<40){n++;mark(p,'jini-pip-free');p=p.parentElement;}" +
        "return 'F|'+(v.videoWidth||0)+'x'+(v.videoHeight||0);" +
        "}catch(e){return '';}})();").replace("__CS_PIP_CSS__", jsQuote(PIP_FILL_CSS))

    /**
     * v2.3.5: PiP 에서 나오거나 페이지를 옮길 때, 씌웠던 클래스만 걷어 원래 화면으로 돌립니다.
     * (댓글·추천 목록이 있던 유튜브 화면이 그대로 돌아옵니다.)
     */
    val PIP_UNFILL: String = "(function(){try{" +
        "var els=window.__csPipFillEls||[];" +
        "for(var i=0;i<els.length;i++){var el=els[i];try{" +
        "if(!el||!el.classList)continue;" +
        "el.classList.remove('jini-pip-fill');" +
        "el.classList.remove('jini-pip-free');" +
        "el.classList.remove('jini-pip-root');" +
        "}catch(e){}}" +
        "window.__csPipFillEls=[];" +
        "var docs=window.__csPipFillDocs||[];" +
        "for(var d=0;d<docs.length;d++){try{var st=docs[d].getElementById('__cs_pip_fill');" +
        "if(st&&st.parentNode)st.parentNode.removeChild(st);}catch(e){}}" +
        "window.__csPipFillDocs=[];" +
        "return 'R';}catch(e){return '';}})();"

    /**
     * v2.3.5 (사용자 지시 2-⛶): 유튜브는 영상을 보기만 하면 컨트롤을 감춥니다(`ytp-autohide`).
     * 그 상태에서는 전체화면 단추가 `opacity:0` 이라 진짜 터치가 단추에 닿지 않습니다.
     * 그래서 손가락 대신 마우스 움직임을 보내고, 감춤 클래스를 걷어 컨트롤을 띄웁니다.
     * (재생을 멈추지 않습니다.)
     */
    val PIP_SHOW_CONTROLS: String = """
(function(){
  try{
    var p = document.querySelector('.html5-video-player') || document.querySelector('video');
    if(!p) return '';
    try{ if(p.classList) p.classList.remove('ytp-autohide'); }catch(e){}
    var r = null;
    try{ r = p.getBoundingClientRect(); }catch(e){ r = null; }
    var x = r ? (r.left + r.width / 2) : (window.innerWidth / 2);
    var y = r ? (r.top + r.height / 2) : (window.innerHeight / 2);
    var i;
    for(i = 0; i < 4; i++){
      try{
        var type = i === 0 ? 'mousemove' : (i === 1 ? 'mouseover' : (i === 2 ? 'pointermove' : 'pointerover'));
        var ev = null;
        if(window.PointerEvent && type.indexOf('pointer') === 0){
          ev = new PointerEvent(type, {bubbles: true, cancelable: true, clientX: x, clientY: y, pointerType: 'mouse'});
        } else if(window.MouseEvent){
          ev = new MouseEvent(type, {bubbles: true, cancelable: true, clientX: x, clientY: y});
        }
        if(ev) p.dispatchEvent(ev);
      }catch(e){}
    }
    return 'S';
  }catch(e){ return ''; }
})();
""".trimIndent()

    /**
     * v2.3.5 (사용자 지시 2-⛶): 플로팅 바의 `⛶` — 지금 영상의 **진짜 전체화면 단추 위치**를
     * 화면 비율(0~1)로 돌려줍니다.
     *
     * JS 로 `requestFullscreen()` 을 부르면 안드로이드 WebView 가 "손가락으로 누른 것"이 아니라
     * 거절합니다. 그래서 앱이 그 자리에 진짜 `MotionEvent` 를 보내야 합니다. 이 스크립트는
     *  - `B|fx|fy` : 전체화면 단추를 찾았고 보입니다 → 여기를 톡 치면 됩니다.
     *  - `H|fx|fy` : 단추는 있는데 컨트롤이 숨었습니다 → 영상 가운데를 한 번 톡 쳐 띄운 뒤 다시 묻습니다.
     *  - `V|fx|fy` : 단추는 없고 일반 `<video controls>` 입니다 → 오른쪽 아래(전체화면 자리)를 칩니다.
     *  - 빈 문자열 : 칠 곳을 찾지 못했습니다.
     */
    val FULLSCREEN_BUTTON: String = """
(function(){
  try{
    function vp(){
      var w = 0, h = 0;
      try{ w = window.innerWidth || 0; h = window.innerHeight || 0; }catch(e){}
      var ox = 0, oy = 0, vw = w, vh = h;
      try{
        var vv = window.visualViewport;
        if(vv && vv.width > 0 && vv.height > 0){
          vw = vv.width; vh = vv.height; ox = vv.offsetLeft || 0; oy = vv.offsetTop || 0;
        }
      }catch(e){}
      if(!vw || !vh) return null;
      return {ox: ox, oy: oy, w: vw, h: vh};
    }
    function frac(el, V){
      try{
        var r = el.getBoundingClientRect();
        if(!r || r.width < 8 || r.height < 8) return null;
        var fx = ((r.left + r.width / 2) - V.ox) / V.w;
        var fy = ((r.top + r.height / 2) - V.oy) / V.h;
        if(fx < 0.02 || fx > 0.98 || fy < 0.02 || fy > 0.98) return null;
        return [fx, fy];
      }catch(e){ return null; }
    }
    function hiddenBy(el){
      try{
        var node = el;
        for(var i = 0; i < 6 && node; i++){
          var cs = null;
          try{ cs = window.getComputedStyle(node); }catch(e){ cs = null; }
          if(cs){
            if(cs.display === 'none' || cs.visibility === 'hidden') return true;
            if(parseFloat(cs.opacity || '1') < 0.05) return true;
          }
          node = node.parentElement;
        }
        var r = el.getBoundingClientRect();
        return !(r && r.width >= 10 && r.height >= 10);
      }catch(e){ return true; }
    }
    function playingVideo(){
      var l = [];
      try{ l = document.querySelectorAll('video'); }catch(e){ l = []; }
      var best = null;
      for(var i = 0; i < l.length; i++){
        var v = l[i];
        if(v.paused || v.ended) continue;
        if((v.clientWidth || 0) < 160 || (v.clientHeight || 0) < 90) continue;
        best = v; break;
      }
      if(!best){
        for(var j = 0; j < l.length; j++){
          if((l[j].videoWidth || 0) > 0){ best = l[j]; break; }
        }
      }
      return best;
    }
    var V = vp();
    if(!V) return '';
    // 유튜브 광고가 재생 중이면 광고를 전체화면으로 키우지 않습니다(앱이 안내합니다).
    var ad = false;
    try{
      var pl = document.querySelector('.html5-video-player');
      if(pl && pl.classList && (pl.classList.contains('ad-showing') || pl.classList.contains('ad-interrupting'))) ad = true;
      if(!ad && document.querySelector('.ad-showing,.ad-interrupting')) ad = true;
    }catch(e){ ad = false; }
    if(ad) return 'A';
    var v = playingVideo();
    var sels = ['button.ytp-fullscreen-button','.ytp-fullscreen-button',
      'button[aria-label*="전체 화면"]','button[aria-label*="전체화면"]',
      'button[aria-label*="Full screen" i]','button[aria-label*="Fullscreen" i]',
      '[role="button"][aria-label*="전체"]','.vjs-fullscreen-control',
      'button[title*="전체 화면"]','button[title*="Fullscreen" i]'];
    var btn = null;
    for(var s = 0; s < sels.length; s++){
      try{ var el = document.querySelector(sels[s]); if(el){ btn = el; break; } }catch(e){}
    }
    if(btn && !hiddenBy(btn)){
      var f = frac(btn, V);
      if(f) return 'B|' + f[0] + '|' + f[1];
    }
    // 컨트롤이 숨었을 때(유튜브 ytp-autohide 등)는 영상 가운데를 한 번 톡 쳐 띄웁니다.
    var autoHide = false;
    try{
      var p = document.querySelector('.html5-video-player');
      if(p && p.classList){
        autoHide = p.classList.contains('ytp-autohide') || p.classList.contains('ytp-hide-controls');
      }
    }catch(e){ autoHide = false; }
    if(btn || autoHide){
      if(v){ var c = frac(v, V); if(c) return 'H|' + c[0] + '|' + c[1]; }
      return 'H|0.5|0.5';
    }
    // 일반 <video controls>: 컨트롤 막대 오른쪽 아래의 전체화면 단추 자리를 칩니다.
    if(v){
      try{
        if(v.controls){
          var r = v.getBoundingClientRect();
          var fx = ((r.right - 26) - V.ox) / V.w;
          var fy = ((r.bottom - 26) - V.oy) / V.h;
          if(fx > 0.02 && fx < 0.98 && fy > 0.02 && fy < 0.98) return 'V|' + fx + '|' + fy;
        }
      }catch(e){}
    }
    return '';
  }catch(e){ return ''; }
})();
""".trimIndent()

    // ------------------------------------------------------------------ v2.0.0

    /**
     * 링크를 꾹 누르면 뜨는 플로팅 미리보기(Peek) — 페이지 쪽 절반 (v2.1.0, 요청 2·3).
     *
     * 손가락을 링크 위에 올려 두면
     *  - touchstart: window.CS.peekArmed() 로 "지금 링크를 누르고 있다"고 알려 줍니다.
     *    (앱이 그동안 WebView 의 기본 길게 누르기 = 글자 선택을 막습니다)
     *  - 0.5초: window.CS.peekStart(url, title) → 앱이 화면 가운데에 미리보기 카드를 띄웁니다.
     *    (v2.3.0: 유튜브 영상 링크면 미리보기 대신 `window.__csYtQueue.menu` 가 대기열 메뉴를 엽니다)
     *  - 3.0초까지 계속 누르고 있으면 window.CS.peekCommit(url) → 카드를 닫고 그 주소로 갑니다.
     *  - 손을 떼거나(touchend/touchcancel) 20px 넘게 움직이면 window.CS.peekCancel() →
     *    카드가 곧바로 사라집니다 (v2.0.0 처럼 남겨 두지 않습니다).
     * 길게 누른 뒤에 오는 짧은 클릭은 한 번 막아, 링크가 그대로 열리지 않게 합니다.
     */
    val PEEK = """
(function(){
  try{
    if(window.__csPeekReady) return;
    window.__csPeekReady = true;
    // v2.3.3: 400ms — 안드로이드 WebView 의 글자 선택(touchcancel)이 먼저 오기 전에 뜨도록 당겼습니다.
    var START = 400, COMMIT = 3000, MOVE = 20;
    var t1 = null, t2 = null, el = null, x0 = 0, y0 = 0, shown = false, fired = false;
    var pendUrl = '', pendTitle = '';

    /** v2.3.3: 지금 꾹 누른 링크가 유튜브 영상이면 대기열 메뉴를 엽니다(열었으면 true). */
    function openQueue(){
      try{
        if(window.__csYtQueue && window.__csYtQueue.menu && window.__csYtQueue.menu(pendUrl, pendTitle)) return true;
      }catch(e){}
      return false;
    }

    function clearTimers(){
      if(t1){ clearTimeout(t1); t1 = null; }
      if(t2){ clearTimeout(t2); t2 = null; }
    }
    function anchorOf(t){
      var from = t;
      while(t && t.tagName && t.tagName !== 'A'){ t = t.parentElement; }
      if(t && t.tagName === 'A') return t;
      // v2.3.3: 유튜브 카드처럼 제목이 링크 바깥에 있어도 카드 안의 영상 링크를 찾습니다.
      // (올라가다 null 이 되었으므로, 처음 누른 요소를 넘깁니다.)
      try{
        if(window.__csYtQueue && window.__csYtQueue.anchorOf) return window.__csYtQueue.anchorOf(from);
      }catch(e){}
      return null;
    }
    function isWeb(u){ return /^https?:/i.test(u || ''); }
    // @JavascriptInterface 는 인수 개수가 정확히 맞아야 부를 수 있습니다.
    function call0(name){
      try{ if(window.CS && window.CS[name]) window.CS[name](); }catch(e){}
    }
    function call1(name, a){
      try{ if(window.CS && window.CS[name]) window.CS[name](a); }catch(e){}
    }
    function call2(name, a, b){
      try{ if(window.CS && window.CS[name]) window.CS[name](a, b); }catch(e){}
    }
    function reset(){
      clearTimers();
      el = null;
      shown = false;
      call0('peekDisarm');
    }
    function cancel(){
      if(shown) call0('peekCancel');
      reset();
    }

    document.addEventListener('touchstart', function(e){
      if(e.touches && e.touches.length > 1){ cancel(); return; }
      var a = anchorOf(e.target);
      if(!a) return;
      if(a.getAttribute('data-lp')) return;
      var u = a.href || '';
      if(!isWeb(u)) return;
      clearTimers();
      el = a; shown = false; fired = false;
      var touch = e.touches && e.touches[0];
      x0 = touch ? touch.clientX : 0;
      y0 = touch ? touch.clientY : 0;
      call0('peekArmed');
      var title = (a.getAttribute('data-title') || a.getAttribute('aria-label') || a.textContent || '')
        .replace(/\s+/g, ' ').replace(/^\s+|\s+$/g, '').slice(0, 120);
      pendUrl = u; pendTitle = title;
      /**
       * v2.3.3: 꾹 누르기가 확정되었을 때 한 번만 합니다.
       * 유튜브 영상 링크면 미리보기 대신 대기열 메뉴("다음 순서로 재생 / 마지막으로 재생")를 엽니다.
       */
      function fire(){
        if(fired || !el) return;
        fired = true;
        if(openQueue()){
          shown = false; el = null;
          return;
        }
        shown = true;
        call2('peekStart', u, title);
      }
      t1 = setTimeout(function(){ t1 = null; fire(); }, START);
      t2 = setTimeout(function(){
        t2 = null;
        if(!el) return;
        shown = false;
        call1('peekCommit', u);
        el = null;
      }, COMMIT);
    }, {passive:true});

    document.addEventListener('touchmove', function(e){
      if(!el && !shown) return;
      var touch = e.touches && e.touches[0];
      if(!touch) return;
      var dx = touch.clientX - x0, dy = touch.clientY - y0;
      if(dx * dx + dy * dy > MOVE * MOVE) cancel();
    }, {passive:true});

    document.addEventListener('touchend', function(){
      // 손을 떼면 미리보기를 곧바로 닫습니다 (카드를 남겨 두지 않습니다).
      if(shown) call0('peekCancel');
      reset();
    }, {passive:true});

    document.addEventListener('touchcancel', function(){
      // v2.3.3: 안드로이드가 글자 선택을 시작하며 touchcancel 을 보내면, 예전에는 타이머를
      // 지워 버려 메뉴가 아예 안 떴습니다. 이제는 그 순간 **대기열 메뉴**를 확정해 띄웁니다.
      // (유튜브가 아니면 예전처럼 아무 일도 하지 않고 조용히 정리합니다.)
      if(!fired && !shown && el){
        fired = true;
        openQueue();
      } else if(shown){
        call0('peekCancel');
      }
      reset();
    }, {passive:true});

    document.addEventListener('click', function(e){
      if(!fired) return;
      fired = false;
      e.preventDefault();
      e.stopPropagation();
    }, true);
  }catch(e){}
})();
""".trimIndent()

    /**
     * 미리보기가 떠 있는 동안 원본 화면을 흐리게 (v2.1.0, 요청 3).
     * Android 12 이상은 WebView 에 직접 블러(RenderEffect)를 걸고, Android 10~11 은 이 CSS 를 씁니다.
     */
    val PEEK_BLUR_ON = "(function(){try{var id='__cs_peek_blur';" +
        "var css='html,body{-webkit-filter:blur(8px) !important;filter:blur(8px) !important;}';" +
        "var st=document.getElementById(id);" +
        "if(!st){st=document.createElement('style');st.id=id;" +
        "(document.head||document.documentElement).appendChild(st);}" +
        "if(st.textContent!==css)st.textContent=css;}catch(e){}})();"

    /** 미리보기가 닫히면 블러를 곧바로 걷어 냅니다. */
    val PEEK_BLUR_OFF = "(function(){try{var st=document.getElementById('__cs_peek_blur');" +
        "if(st&&st.parentNode)st.parentNode.removeChild(st);}catch(e){}})();"

}
