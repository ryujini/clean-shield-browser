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

    /** Finds playable videos from the DOM and from resource timing, and hooks fetch/XHR. */
    val VIDEO = """
(function(){
  function report(list){
    try{ if(window.CS && window.CS.onMedia) window.CS.onMedia(JSON.stringify(list)); }catch(e){}
  }
  function isMedia(u){
    if(!u) return false;
    if(u.indexOf('blob:') === 0 || u.indexOf('data:') === 0) return false;
    return /\.(m3u8|mp4|webm|m4v)(\?|#|${'$'})/i.test(u);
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
  }
  window.__csVideoScan = scan;
  scan();
  setTimeout(scan, 1200);
  setTimeout(scan, 3500);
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
