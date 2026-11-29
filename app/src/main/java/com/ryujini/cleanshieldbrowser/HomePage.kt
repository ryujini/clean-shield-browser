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
.hd .mark{width:34px;height:34px;flex:0 0 auto;display:block}
.hd h1{font-size:1.32em;margin:0;letter-spacing:-0.4px;font-weight:800}
.hd .sp{flex:1 1 auto}
a.ai{display:inline-flex;align-items:center;gap:4px;background:$card;border:1px solid $cardBorder;color:$text;text-decoration:none;font-size:.85em;font-weight:700;padding:7px 12px;border-radius:20px}
p.sub{color:$sub;font-size:.86em;margin:2px 0 14px;line-height:1.45}
/* v2.0.0: 즐겨찾기는 한 줄 5칸 - 카드가 작고 촘촘해도 줄바꿈되지 않습니다. */
.grid{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:6px;margin-bottom:2px}
a.fav{display:flex;flex-direction:column;align-items:center;gap:4px;padding:8px 2px 6px;background:$card;border:1px solid $cardBorder;border-radius:12px;text-decoration:none;color:$text;min-width:0;overflow:hidden}
.fav-ic{width:26px;height:26px;border-radius:13px;background:$rankBg;color:$rankFg;font-size:.85em;font-weight:800;display:flex;align-items:center;justify-content:center;flex:0 0 auto}
.fav-tx{font-size:.66em;color:$sub;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
@media(min-width:640px){.grid{grid-template-columns:repeat(8,minmax(0,1fr))}}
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
  ${FAIRY}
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

    /**
     * 첫 화면 제목 옆의 요정 지니 (v2.0.0). 런처 아이콘과 같은 그림을 민트 원 위에 올렸습니다.
     * 앱 안에서는 34px 로 작게 보이므로, 도형은 원 안에서 조금 크게(1.18배) 그립니다.
     */
    private val FAIRY = """
<svg class="mark" viewBox="0 0 108 108" xmlns="http://www.w3.org/2000/svg">
<defs>
<linearGradient id="jbg2" x1="0" y1="0" x2="1" y2="1">
<stop offset="0" stop-color="#8FF6C6"/><stop offset="0.5" stop-color="#3BD998"/><stop offset="1" stop-color="#0B8F5B"/>
</linearGradient>
<linearGradient id="jbody2" x1="0.3" y1="0.2" x2="0.7" y2="0.85">
<stop offset="0" stop-color="#A6FACA"/><stop offset="1" stop-color="#37CC84"/>
</linearGradient>
</defs>
<circle cx="54" cy="54" r="54" fill="url(#jbg2)"/>
<g transform="translate(54,54) scale(1.18) translate(-54,-54)">
<path d="M44.8,49.2 C37.8,43.4 29.8,38.0 22.9,37.0 C21.6,36.9 22.0,38.8 23.6,40.6 C27.4,45.4 36.4,51.6 44.8,52.8 Z" fill="#CFF2FF" opacity="0.58"/>
<path d="M63.2,49.2 C70.2,43.4 78.2,38.0 85.1,37.0 C86.4,36.9 86.0,38.8 84.4,40.6 C80.6,45.4 71.6,51.6 63.2,52.8 Z" fill="#CFF2FF" opacity="0.58"/>
<path d="M45.0,57.6 C39.2,57.4 33.2,58.4 29.2,60.6 C26.4,62.2 27.2,65.6 30.4,65.2 C35.4,64.6 41.6,61.6 45.4,59.8 Z" fill="#CFF2FF" opacity="0.5"/>
<path d="M63.0,57.6 C68.8,57.4 74.8,58.4 78.8,60.6 C81.6,62.2 80.8,65.6 77.6,65.2 C72.6,64.6 66.4,61.6 62.6,59.8 Z" fill="#CFF2FF" opacity="0.5"/>
<path d="M44.2,50.2 C38.0,46.0 31.6,42.0 26.4,39.8" fill="none" stroke="#FFFFFF" stroke-width="0.5" stroke-linecap="round" opacity="0.5"/>
<path d="M63.8,50.2 C70.0,46.0 76.4,42.0 81.6,39.8" fill="none" stroke="#FFFFFF" stroke-width="0.5" stroke-linecap="round" opacity="0.5"/>
<path d="M54,38.6 C62.6,38.6 68.6,45.2 68.6,55.4 C68.6,66.6 62.4,74 54,74 C45.6,74 39.4,66.6 39.4,55.4 C39.4,45.2 45.4,38.6 54,38.6 Z" fill="url(#jbody2)"/>
<path d="M54,48.6 C59.6,48.6 63,53.2 63,58.4 C63,64 59.2,68.6 54,68.6 C48.8,68.6 45,64 45,58.4 C45,53.2 48.4,48.6 54,48.6 Z" fill="#EDFFF4" opacity="0.62"/>
<path d="M46.0,58.05 C47.55,58.05 48.8,58.92 48.8,60 C48.8,61.08 47.55,61.95 46.0,61.95 C44.45,61.95 43.2,61.08 43.2,60 C43.2,58.92 44.45,58.05 46.0,58.05 Z" fill="#FF9DBB" opacity="0.6"/>
<path d="M62.0,58.05 C63.55,58.05 64.8,58.92 64.8,60 C64.8,61.08 63.55,61.95 62.0,61.95 C60.45,61.95 59.2,61.08 59.2,60 C59.2,58.92 60.45,58.05 62.0,58.05 Z" fill="#FF9DBB" opacity="0.6"/>
<path d="M48.4,51.45 C49.84,51.45 51.0,52.86 51.0,54.6 C51.0,56.34 49.84,57.75 48.4,57.75 C46.96,57.75 45.8,56.34 45.8,54.6 C45.8,52.86 46.96,51.45 48.4,51.45 Z" fill="#12382B"/>
<path d="M59.6,51.45 C61.04,51.45 62.2,52.86 62.2,54.6 C62.2,56.34 61.04,57.75 59.6,57.75 C58.16,57.75 57.0,56.34 57.0,54.6 C57.0,52.86 58.16,51.45 59.6,51.45 Z" fill="#12382B"/>
<path d="M47.65,52.55 C48.15,52.55 48.55,52.95 48.55,53.45 C48.55,53.95 48.15,54.35 47.65,54.35 C47.15,54.35 46.75,53.95 46.75,53.45 C46.75,52.95 47.15,52.55 47.65,52.55 Z" fill="#FFFFFF"/>
<path d="M58.85,52.55 C59.35,52.55 59.75,52.95 59.75,53.45 C59.75,53.95 59.35,54.35 58.85,54.35 C58.35,54.35 57.95,53.95 57.95,53.45 C57.95,52.95 58.35,52.55 58.85,52.55 Z" fill="#FFFFFF"/>
<path d="M50.4,62.4 Q54,65.8 57.6,62.4" fill="none" stroke="#12382B" stroke-width="1.55" stroke-linecap="round"/>
<path d="M54.2,39.4 C53.8,36.4 54.6,33.8 56.4,32.4" fill="none" stroke="#2FB877" stroke-width="1.9" stroke-linecap="round"/>
<path d="M56.2,32.6 C58.2,29.0 62.4,28.6 64.6,31.0 C62.4,34.0 58.4,34.4 56.2,32.6 Z" fill="#2FB877"/>
<path d="M27.8,29.2 Q28.5,32.9 32.2,33.6 Q28.5,34.3 27.8,38.0 Q27.1,34.3 23.4,33.6 Q27.1,32.9 27.8,29.2 Z" fill="#FFD45C"/>
<path d="M79.4,34.6 Q79.9,37.3 82.6,37.8 Q79.9,38.3 79.4,41.0 Q78.9,38.3 76.2,37.8 Q78.9,37.3 79.4,34.6 Z" fill="#D9FFEF"/>
<path d="M71.6,74.8 Q72.0,77.0 74.2,77.4 Q72.0,77.8 71.6,80.0 Q71.2,77.8 69.0,77.4 Q71.2,77.0 71.6,74.8 Z" fill="#FFD45C"/>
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
