package com.ryujini.cleanshieldbrowser

/**
 * 첫 화면 (v1.6.0).
 *
 * 위에서부터 새 토끼 아이콘 + ✨ AI, 즐겨찾기(기본 5곳 + 사용자가 추가한 곳), 자주 가는
 * 사이트 TOP 5(오른쪽에 방문 횟수), 🔥 실시간 인기 검색어 1~10위 순서입니다.
 * 다크모드·글꼴·글자 크기는 넘겨받은 값으로 그리므로 홈을 다시 만들면 바로 반영됩니다.
 *
 * 길게 누르기는 페이지 안에서 시간을 재다가 [HomeBridge] 를 거쳐 앱으로 알립니다.
 * (안드로이드 WebView 는 길게 누르면 글자를 선택하려 하므로 touchstart 타이머로 직접 셉니다.)
 */
object HomePage {

    /** 즐겨찾기 한 칸. pinned=false 이면 기본 제공(구글·유튜브·…)입니다. */
    data class Fav(val label: String, val url: String, val pinned: Boolean)

    data class Params(
        val dark: Boolean,
        val fontStack: String,
        val fontFace: String,
        val fontScale: Int,
        val favorites: List<Fav>,
        val top: List<VisitStats.Entry>,
        val trending: List<String>,
        val trendingSource: String
    )

    fun html(p: Params): String {
        val scale = (p.fontScale.coerceIn(85, 130)) / 100f
        val base = 14.0f * scale

        val bg = if (p.dark) "#0f1218" else "#f4f6fa"
        val card = if (p.dark) "#1a2029" else "#ffffff"
        val cardBorder = if (p.dark) "#232c38" else "#e6eaf2"
        val text = if (p.dark) "#e9edf3" else "#1b2130"
        val sub = if (p.dark) "#8b95a1" else "#6c7684"
        val faint = if (p.dark) "#5f6b7a" else "#98a1ae"
        val rankBg = if (p.dark) "#243044" else "#e8effb"
        val rankFg = if (p.dark) "#9db6e8" else "#3b73c8"
        val tipBg = if (p.dark) "#141a22" else "#eef2f8"

        val favorites = StringBuilder()
        for (fav in p.favorites) {
            val initial = fav.label.take(1)
            favorites.append("<a class=\"fav\" data-lp=\"fav\" data-url=\"").append(escape(fav.url))
                .append("\" data-title=\"").append(escape(fav.label))
                .append("\" href=\"").append(escape(fav.url)).append("\">")
                .append("<span class=\"fav-ic\">").append(escape(initial)).append("</span>")
                .append("<span class=\"fav-tx\">").append(escape(fav.label)).append("</span>")
                .append("</a>")
        }

        val ranking = StringBuilder()
        if (p.top.isEmpty()) {
            ranking.append("<div class=\"empty\">아직 자주 가는 사이트가 없어요.<br>")
            ranking.append("주소창에 사이트 주소를 넣어 둘러보면, 많이 간 곳이 여기에 1~5위로 쌓입니다.")
            ranking.append("<br><span class=\"hint\">사이트를 길게 누르면 즐겨찾기에 넣거나 목록에서 뺄 수 있어요.</span></div>")
        } else {
            for ((index, item) in p.top.withIndex()) {
                ranking.append("<a class=\"rank\" data-lp=\"rank\" data-url=\"").append(escape(item.url))
                    .append("\" data-title=\"").append(escape(item.title))
                    .append("\" href=\"").append(escape(item.url)).append("\">")
                ranking.append("<span class=\"no\">").append(index + 1).append("</span>")
                ranking.append("<span class=\"ti\">").append(escape(item.title)).append("</span>")
                ranking.append("<span class=\"ho\">").append(escape(item.host)).append("</span>")
                ranking.append("<span class=\"ct\">").append(item.count).append("회</span>")
                ranking.append("</a>")
            }
        }

        val trends = StringBuilder()
        if (p.trending.isNotEmpty()) {
            trends.append("<div class=\"sec\"><span>🔥 실시간 인기 검색어</span>")
            trends.append("<span class=\"k\">1~10위</span></div><div class=\"trend\">")
            for ((index, keyword) in p.trending.withIndex()) {
                trends.append("<a class=\"tw\" href=\"")
                    .append(escape(naverSearch(keyword))).append("\">")
                trends.append("<span class=\"tn\">").append(index + 1).append("</span>")
                trends.append("<span class=\"tk\">").append(escape(keyword)).append("</span>")
                trends.append("</a>")
            }
            trends.append("</div>")
            if (p.trendingSource.isNotBlank()) {
                trends.append("<div class=\"src\">").append(escape(p.trendingSource))
                    .append(" 실시간 순위 · 누르면 네이버에서 검색합니다</div>")
            }
        }

        return """
<!DOCTYPE html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
<style>
${p.fontFace}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;background:$bg;color:$text;font-family:${p.fontStack};font-size:${base}px;line-height:1.5}
.wrap{padding:18px 16px 28px;max-width:780px;margin:0 auto}
.hd{display:flex;align-items:center;gap:9px;margin:2px 0 4px}
.hd .bunny{width:34px;height:34px;flex:0 0 auto;display:block}
.hd h1{font-size:1.32em;margin:0;letter-spacing:-0.4px;font-weight:800}
.hd .sp{flex:1 1 auto}
a.ai{display:inline-flex;align-items:center;gap:4px;background:$card;border:1px solid $cardBorder;color:$text;text-decoration:none;font-size:.85em;font-weight:700;padding:7px 12px;border-radius:20px}
p.sub{color:$sub;font-size:.86em;margin:2px 0 14px;line-height:1.45}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(110px,1fr));gap:8px;margin-bottom:2px}
a.fav{display:flex;flex-direction:column;align-items:center;gap:5px;padding:10px 2px 8px;background:$card;border:1px solid $cardBorder;border-radius:14px;text-decoration:none;color:$text;min-width:0}
.fav-ic{width:30px;height:30px;border-radius:15px;background:$rankBg;color:$rankFg;font-size:.95em;font-weight:800;display:flex;align-items:center;justify-content:center}
.fav-tx{font-size:.72em;color:$sub;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.sec{display:flex;align-items:baseline;justify-content:space-between;margin:20px 2px 8px;font-size:.95em;color:$text;font-weight:800;letter-spacing:-0.2px}
.sec .k{color:$faint;font-size:.72em;font-weight:600}
a.rank{display:flex;align-items:center;background:$card;border:1px solid $cardBorder;border-radius:13px;padding:11px 12px;margin-bottom:7px;color:$text;text-decoration:none;overflow:hidden}
a.rank .no{width:22px;height:22px;border-radius:11px;background:$rankBg;color:$rankFg;font-size:.78em;font-weight:800;display:inline-flex;align-items:center;justify-content:center;margin-right:10px;flex:0 0 auto}
a.rank .ti{flex:1 1 auto;min-width:0;font-size:.95em;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
a.rank .ho{color:$faint;font-size:.72em;margin-left:8px;flex:0 0 auto;max-width:30%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
a.rank .ct{color:$rankFg;font-size:.75em;font-weight:800;margin-left:8px;flex:0 0 auto}
.empty{background:$card;border:1px dashed $cardBorder;border-radius:13px;padding:13px;color:$sub;font-size:.86em;line-height:1.6}
.empty .hint{color:$faint;font-size:.9em}
.trend{display:flex;flex-direction:column;background:$card;border:1px solid $cardBorder;border-radius:14px;overflow:hidden}
a.tw{display:flex;align-items:center;gap:10px;padding:9px 13px;color:$text;text-decoration:none;border-bottom:1px solid $cardBorder}
a.tw:last-child{border-bottom:none}
a.tw .tn{width:18px;color:$rankFg;font-weight:800;font-size:.8em;flex:0 0 auto}
a.tw .tk{font-size:.9em;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.src{color:$faint;font-size:.68em;margin:6px 2px 0}
a.util{display:block;text-align:center;background:$rankBg;color:$rankFg;border-radius:13px;padding:12px;font-size:.92em;font-weight:800;text-decoration:none;margin-top:18px}
.tip{background:$tipBg;border-radius:14px;padding:12px 13px;font-size:.8em;color:$sub;line-height:1.65;margin-top:14px}
.tip b{color:$text}
.press{opacity:.55}
</style></head><body><div class="wrap">

<div class="hd">
  ${BUNNY}
  <h1>지니브라우저</h1>
  <span class="sp"></span>
  <a class="ai" href="#" onclick="try{window.CS.openAiChat();}catch(e){};return false;">✨ AI</a>
</div>
<p class="sub">광고·팝업·강제 이동을 막고, 영상은 저장하고, 페이지는 한 번에 한국어로.</p>

<div class="grid">$favorites</div>

<div class="sec"><span>자주 가는 사이트</span><span class="k">TOP 5</span></div>
$ranking

$trends

<a class="util" href="#" onclick="try{window.CS.openDownloads();}catch(e){};return false;">📁 다운로드 목록 열기</a>

<div class="tip">주소창에 주소나 검색어를 넣어 보세요. 영상이 있는 페이지에서 위 <b>⬇</b> 가 켜지면 눌러 저장하고,
아래 <b>🌐한</b> 은 영어·일본어 페이지를 한국어로 바꿉니다. <b>🏠</b> 는 이 첫 화면으로, <b>EN</b> 은 한글을 영어로 바꾸는 버튼입니다.
🛡 설정에서 <b>다크모드·글꼴·글자 크기·취침 타이머·새 버전 확인</b>을 바꿀 수 있어요.</div>
</div>
${longPressScript()}
</body></html>
""".trimIndent()
    }

    /** 홈 상단의 새 토끼 아이콘 (런처 아이콘과 같은 그림을 민트 원 위에). */
    private val BUNNY = """
<svg class="bunny" viewBox="0 0 108 108" xmlns="http://www.w3.org/2000/svg">
<defs><linearGradient id="jbg" x1="0" y1="0" x2="1" y2="1">
<stop offset="0" stop-color="#63E39A"/><stop offset="0.55" stop-color="#35C878"/><stop offset="1" stop-color="#12A05D"/>
</linearGradient></defs>
<circle cx="54" cy="54" r="54" fill="url(#jbg)"/>
<g>
<path d="M44,46 Q34.5,38 36.8,26.6 Q39,18.5 45.2,21 Q50.4,23.6 48.4,35.4 Q47.2,43 44,46 Z" fill="#FFFDF6"/>
<path d="M64,46 Q73.5,38 71.2,26.6 Q69,18.5 62.8,21 Q57.6,23.6 59.6,35.4 Q60.8,43 64,46 Z" fill="#FFFDF6"/>
<path d="M44.6,42 Q39,36 40.4,28.6 Q41.8,23 44.6,24.6 Q47.2,27 46.4,34.4 Q46,39 44.6,42 Z" fill="#FFB4C8"/>
<path d="M63.4,42 Q69,36 67.6,28.6 Q66.2,23 63.4,24.6 Q60.8,27 61.6,34.4 Q62,39 63.4,42 Z" fill="#FFB4C8"/>
<path d="M54,30 C67.4,30 77,40.4 77,55 C77,69.6 67.4,79 54,79 C40.6,79 31,69.6 31,55 C31,40.4 40.6,30 54,30 Z" fill="#FFFDF6"/>
<path d="M41.2,59.2 a5.2,4.4 0 1,0 0,8.8 a5.2,4.4 0 1,0 0,-8.8 Z" fill="#FFA6BC"/>
<path d="M66.8,59.2 a5.2,4.4 0 1,0 0,8.8 a5.2,4.4 0 1,0 0,-8.8 Z" fill="#FFA6BC"/>
<path d="M45.4,50 a4.2,4.6 0 1,0 0,9.2 a4.2,4.6 0 1,0 0,-9.2 Z" fill="#2E3B33"/>
<path d="M62.6,50 a4.2,4.6 0 1,0 0,9.2 a4.2,4.6 0 1,0 0,-9.2 Z" fill="#2E3B33"/>
<path d="M46.8,50.9 a1.5,1.5 0 1,0 0,3 a1.5,1.5 0 1,0 0,-3 Z" fill="#FFFFFF"/>
<path d="M64,50.9 a1.5,1.5 0 1,0 0,3 a1.5,1.5 0 1,0 0,-3 Z" fill="#FFFFFF"/>
<path d="M49.4,63.6 Q54,68.4 58.6,63.6" fill="none" stroke="#3A4740" stroke-width="2.4" stroke-linecap="round"/>
</g>
</svg>
""".trimIndent()

    fun naverSearch(keyword: String): String =
        "https://m.search.naver.com/search.naver?query=" + java.net.URLEncoder.encode(keyword, "UTF-8")

    /**
     * 길게 누르기(0.55초) → 앱에 알리기. 길게 누른 뒤에는 손을 떼도 링크가 열리지 않도록
     * 클릭을 한 번 막습니다. 데스크톱 브라우저의 오른쪽 클릭(contextmenu)도 같이 받습니다.
     */
    private fun longPressScript(): String = """
<script>
(function(){
  var LONG = 550;
  function call(el){
    try{
      if(window.CS && window.CS.homeLongPress){
        window.CS.homeLongPress(el.getAttribute('data-lp') || 'rank',
          el.getAttribute('data-url') || '', el.getAttribute('data-title') || '');
      }
    }catch(e){}
  }
  function bind(el){
    if(el.__csLpBound) return;
    el.__csLpBound = 1;
    var timer = null, fired = false;
    function clear(){ if(timer){ clearTimeout(timer); timer = null; } }
    el.addEventListener('touchstart', function(){ fired = false; clear(); timer = setTimeout(function(){ timer = null; fired = true; try{ el.classList.add('press'); }catch(e){} call(el); }, LONG); }, {passive:true});
    el.addEventListener('touchmove', clear, {passive:true});
    el.addEventListener('touchend', function(){ clear(); try{ el.classList.remove('press'); }catch(e){} }, {passive:true});
    el.addEventListener('touchcancel', function(){ clear(); try{ el.classList.remove('press'); }catch(e){} }, {passive:true});
    el.addEventListener('click', function(e){ if(fired){ fired = false; e.preventDefault(); e.stopPropagation(); } }, true);
    el.addEventListener('contextmenu', function(e){ e.preventDefault(); call(el); });
  }
  function scan(){
    var list = document.querySelectorAll('[data-lp]');
    for(var i = 0; i < list.length; i++) bind(list[i]);
  }
  if(document.readyState === 'loading') document.addEventListener('DOMContentLoaded', scan); else scan();
  setTimeout(scan, 600);
})();
</script>
""".trimIndent()

    /** 제목·주소에 들어 있는 HTML 특수문자를 그대로 보여 주기 위한 처리. */
    private fun escape(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
