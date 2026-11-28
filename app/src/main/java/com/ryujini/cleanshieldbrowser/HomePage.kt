package com.ryujini.cleanshieldbrowser

/**
 * 첫 화면 (v1.5.0).
 *
 * 고정 바로가기는 구글·유튜브·네이버·네이버웹툰 네 개만 두고, 그 아래에 실제로 자주 간
 * 사이트를 1~5위로 보여 줍니다. 순위는 [VisitStats] 가 페이지가 열릴 때마다 세어 둔 방문
 * 횟수입니다. 목록은 홈으로 돌아올 때마다 새로 만들어 지므로 따로 새로 고칠 필요가 없습니다.
 */
object HomePage {

    fun html(top: List<VisitStats.Entry>): String {
        val ranking = StringBuilder()
        if (top.isEmpty()) {
            ranking.append("<div class=\"empty\">아직 자주 가는 사이트가 없어요.<br>")
            ranking.append("주소창에 사이트 주소를 넣어 둘러보면, 많이 간 곳이 여기에 1~5위로 쌓입니다.</div>")
        } else {
            for ((index, item) in top.withIndex()) {
                ranking.append("<a class=\"rank\" href=\"").append(escape(item.url)).append("\">")
                ranking.append("<span class=\"no\">").append(index + 1).append("</span>")
                ranking.append("<span class=\"ti\">").append(escape(item.title)).append("</span>")
                ranking.append("<span class=\"ho\">").append(escape(item.host)).append("</span>")
                ranking.append("</a>")
            }
        }

        return """
<!DOCTYPE html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{margin:0;font-family:-apple-system,Roboto,sans-serif;background:#0f1218;color:#e9edf3}
.wrap{padding:24px 18px 30px}
h1{font-size:21px;margin:0 0 6px;letter-spacing:-0.3px}
p.sub{color:#8b95a1;font-size:13px;margin:0 0 18px;line-height:1.5}
a.card{display:flex;justify-content:space-between;align-items:center;background:#1a2029;border-radius:14px;padding:15px 16px;margin-bottom:9px;color:#e9edf3;text-decoration:none;font-size:15px}
a.card span.t{color:#8b95a1;font-size:12px}
.sec{display:flex;align-items:baseline;justify-content:space-between;margin:22px 2px 10px;font-size:13.5px;color:#cfd8e3;font-weight:700;letter-spacing:-0.2px}
.sec span.k{color:#5f6b7a;font-size:11px;font-weight:600}
a.rank{display:flex;align-items:center;background:#151b24;border:1px solid #1f2733;border-radius:12px;padding:12px 14px;margin-bottom:7px;color:#e9edf3;text-decoration:none;overflow:hidden}
a.rank .no{width:22px;height:22px;border-radius:11px;background:#243044;color:#9db6e8;font-size:11.5px;font-weight:700;display:inline-flex;align-items:center;justify-content:center;margin-right:11px;flex:0 0 auto}
a.rank .ti{flex:1 1 auto;min-width:0;font-size:14px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
a.rank .ho{color:#6c7684;font-size:11px;margin-left:8px;flex:0 0 auto;max-width:38%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.empty{background:#151b24;border:1px dashed #263040;border-radius:12px;padding:14px;color:#7c8794;font-size:12.5px;line-height:1.6}
a.util{display:block;text-align:center;background:#1b2a45;color:#9db6e8;border-radius:12px;padding:13px;font-size:13.5px;font-weight:700;text-decoration:none;margin-top:16px}
.tip{background:#141a22;border:1px solid #232c38;border-radius:14px;padding:14px;font-size:12.5px;color:#9aa4b2;line-height:1.7;margin-top:16px}
.tip b{color:#cfd8e3}
</style></head><body><div class="wrap">
<h1>🛡 지니브라우저</h1>
<p class="sub">광고·팝업·강제 이동을 막고, 영상은 저장하고, 페이지는 한 번에 한국어로 바꿉니다.</p>
<a class="card" href="https://www.google.com"><b>Google</b><span class="t">검색</span></a>
<a class="card" href="https://m.youtube.com"><b>유튜브</b><span class="t">영상</span></a>
<a class="card" href="https://m.naver.com"><b>네이버</b><span class="t">검색</span></a>
<a class="card" href="https://m.comic.naver.com"><b>네이버웹툰</b><span class="t">만화</span></a>
<div class="sec"><span>자주 가는 사이트</span><span class="k">TOP 5</span></div>
$ranking
<a class="util" href="#" onclick="try{window.CS.openDownloads();}catch(e){};return false;">📁 다운로드 목록 열기</a>
<div class="tip">위 주소창에 주소나 검색어를 입력하세요.<br>
영상이 있는 페이지에서 상단 <b>⬇</b> 아이콘이 켜지면 눌러서 저장하고, 아래 <b>🌐한</b> 을 누르면 영어·일본어 페이지가 한국어로 바뀝니다. 다시 누르면 원문으로 돌아갑니다.<br>
<b>🏠</b> 은 이 첫 화면으로 돌아오는 버튼, <b>EN</b> 은 한글을 영어로 바꾸는 버튼입니다. 웹페이지 검색창에 한글을 넣은 상태에서 누르면 그 칸의 글이 바로 영어로 바뀌고, 아니면 주소창의 한글 검색어나 방금 복사한 글을 바꿉니다.<br>
주소창 앞의 <b>🔒</b> 는 보안 연결(HTTPS), <b>⚠</b> 는 보안 연결이 아니라는 표시입니다. 유튜브에서는 광고가 뜨지 않고, 🛡 설정에서 백그라운드 재생을 켜면 화면을 꺼도 소리가 계속 납니다. 아래 <b>🔊</b> 을 누르면 본문만 4~6문장으로 요약해 여성 음성으로 읽어 주고, 다시 누르면 멈춥니다.</div>
</div></body></html>
""".trimIndent()
    }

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
