package com.ryujini.cleanshieldbrowser

/**
 * VPNGate 가 내주는 `.ovpn` 설정 글을 **앱 안 OpenVPN 엔진에 그대로 넘길 수 있는 글**로 다듬습니다
 * (v2.3.1, 요구사항 1·2).
 *
 * v2.3.0 까지는 이 글을 파일로 만들어 폰의 다른 OpenVPN 앱에 넘겼습니다. v2.3.1 부터는
 * 이 글을 그대로 `com.tim.openvpn` 엔진(OpenVPN 3 코어, `libovpn3.so`)에 주어 앱 안에서
 * 터널을 엽니다. 엔진은 `configuration` 이 비어 있지 않으면 **손대지 않고 그대로** 읽으므로,
 * 필요한 최소한만 여기서 정리합니다.
 *
 * ## 다듬는 것 (그리고 다듬지 않는 것)
 *
 * - 줄바꿈을 LF 로 맞추고, 끝에 줄바꿈 하나를 둡니다(엔진이 마지막 줄을 잘라 먹지 않게).
 * - `remote` 줄이 없거나, 골라 둔 서버 주소와 다르면 **골라 둔 서버로** 다시 적습니다.
 *   (목록을 받은 뒤 그 서버가 죽어 다른 서버를 골랐을 때 설정과 실제 주소가 어긋나지 않게.)
 * - `client`·`dev tun` 이 빠져 있으면 넣습니다. VPNGate 글이 아니어도 최소한 tun 클라이언트로 읽히게.
 * - 그 밖의 줄(암호·인증·인증서·압축…)은 **한 줄도 바꾸지 않습니다.** VPNGate 서버가 내준
 *   그대로가 다른 OpenVPN 앱에서 실제로 붙던 설정이기 때문입니다.
 *
 * 순수 계산이라 기기 없이 단위 테스트로 고정해 둡니다([VpnProfileTest]).
 */
object VpnProfile {

    /** `remote` 줄에 포트가 없을 때 쓸 포트. VPNGate 는 443 을 씁니다. */
    const val DEFAULT_PORT = 443

    /** `remote` 줄에 방식이 없을 때 쓸 방식. VPNGate 는 tcp 를 권합니다. */
    const val DEFAULT_PROTOCOL = "tcp"

    /**
     * [raw] 를 [serverIp] 서버로 붙는 설정 글로 다듬습니다.
     * [raw] 가 비어 있으면 빈 문자열을 돌려줍니다(부르는 쪽이 오류로 봅니다).
     */
    fun normalize(raw: String, serverIp: String): String {
        if (raw.isBlank()) return ""
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n').toMutableList()

        // 파일 끝의 빈 줄은 잠시 걷어 두고, 마지막에 정확히 한 줄만 붙입니다.
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)

        val remoteIndexes = lines.indices.filter { lines[it].trim().startsWith("remote ") }
        val wanted = remoteLine(lines.getOrNull(remoteIndexes.firstOrNull() ?: -1), serverIp)

        if (remoteIndexes.isEmpty()) {
            // `client` 바로 뒤에 넣어, 다른 줄의 뜻을 흔들지 않습니다.
            val at = lines.indexOfFirst { it.trim() == "client" }
            lines.add(if (at >= 0) at + 1 else 0, wanted)
        } else {
            // 여러 개면 첫 줄만 남기고 지웁니다(엔진이 마지막 remote 를 고르는 일을 막습니다).
            for (index in remoteIndexes.drop(1).reversed()) lines.removeAt(index)
            lines[remoteIndexes.first()] = wanted
        }

        val trimmed = lines.map { it.trimEnd() }.toMutableList()
        if (trimmed.none { it.trim() == "client" }) trimmed.add(0, "client")
        if (trimmed.none { it.trim().startsWith("dev ") }) trimmed.add(1, "dev tun")

        return trimmed.joinToString("\n") + "\n"
    }

    /**
     * 골라 둔 서버로 향하는 `remote` 줄. 원래 줄에 있던 **포트·방식은 살립니다**
     * (서버가 UDP 1194 를 내줬는데 443/tcp 로 바꿔 버리면 붙지 않습니다).
     */
    fun remoteLine(original: String?, serverIp: String): String {
        val parts = original?.trim()?.split(Regex("\\s+")) ?: emptyList()
        val port = parts.getOrNull(2)?.toIntOrNull() ?: DEFAULT_PORT
        val protocol = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: DEFAULT_PROTOCOL
        return "remote $serverIp $port $protocol"
    }

    /**
     * 설정 글에서 `remote` 주소만 뽑습니다. 없으면 null. (지금 붙어 있는 서버를 화면에 보일 때 씁니다.)
     */
    fun remoteHost(profile: String): String? {
        return profile.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("remote ") }
            ?.split(Regex("\\s+"))
            ?.getOrNull(1)
    }
}
