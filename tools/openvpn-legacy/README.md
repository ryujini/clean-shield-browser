# OpenVPN 3 엔진 — VPNGate 구형 암호(compat) 판 `1.1.3-jini.1`

## 왜 고쳤나 (v2.3.2, VPN 수정 1)

v2.3.1 은 `io.github.tim06:openvpn:1.1.3`(OpenVPN 3 코어 `libovpn3.so`, Apache-2.0)으로
앱 안 터널을 열었습니다. 그런데 VPNGate 의 공개 서버(SoftEther)는 아직

```
cipher AES-128-CBC
auth SHA1
```

로 협상합니다. 라이브러리의 `OpenVPNThreadv3.setConfig()` 는

* `config.setEnableLegacyAlgorithms(false)` — 못 박혀 있고,
* `config.setEnableNonPreferredDCAlgorithms(...)` — 아예 부르지 않습니다(기본 false).

OpenVPN 3 코어는 이 두 값이 꺼져 있으면 **AEAD 암호(AES-GCM·CHACHA20)만** 데이터 채널에
허용합니다(`openvpn/crypto/cryptoalgs.hpp` 의 `allow_default_dc_algs`:
`preferred && alg.mode() != AEAD → 제외`). 그래서 CBC 서버와는 암호 협상에서 실패하고,
엔진은 `CONNECTED` 를 주지 않은 채 `CONNECTING` 에 머뭅니다. 그동안 VpnService 가 잡은
터널로 트래픽이 들어가 인터넷이 막힙니다(사용자 신고: `연결 중…` + 유튜브 뮤직 먹통).

ics-openvpn 의 `compat-mode` 와 같은 두 깃발을 켜면 해결됩니다.

## 무엇을 고쳤나

`src/com/tim/openvpn/OpenVPNThreadv3.java` — 원본 1.1.3 소스에서 **세 줄**만 다릅니다.

```java
config.setEnableLegacyAlgorithms(true);          // 원본: false
config.setEnableNonPreferredDCAlgorithms(true);  // 원본: 호출 없음(주석 처리)
config.setConnTimeout(20);                       // 원본: 호출 없음(코어 기본값)
```

`setConnTimeout(20)` 은 앱 쪽 20초 감시 시계와 같은 값으로, 코어 자체의 연결 시도도
20초에서 끊기게 합니다.

나머지 클래스·리소스·`.so` 는 원본 AAR 그대로입니다.

## 판을 다시 만드는 방법 (재현)

```bash
# 1) 원본 AAR·소스 받기
curl -O https://repo1.maven.org/maven2/io/github/tim06/openvpn/1.1.3/openvpn-1.1.3.aar
curl -O https://repo1.maven.org/maven2/io/github/tim06/openvpn/1.1.3/openvpn-1.1.3-sources.jar

# 2) 위 소스(OpenVPNThreadv3.java)를 android.jar + AAR classes.jar + 의존 AAR 들로 컴파일
#    (javac --release 17, Android SDK 34)

# 3) AAR 의 classes.jar 안에서 com/tim/openvpn/OpenVPNThreadv3.class 만 바꿔 다시 묶기
#    -> local-maven/io/github/tim06/openvpn/1.1.3-jini.1/openvpn-1.1.3-jini.1.aar
```

`local-maven` 의 `.pom` 은 원본 1.1.3 의 POM 에서 `<version>` 만 `1.1.3-jini.1` 로 바꾼
것입니다(전이 의존성 유지). `settings.gradle.kts` 의 저장소 목록 맨 앞에 이 폴더가 있습니다.

## 라이선스

원본은 Apache License 2.0 (tim06/VPNProtocols). 고친 파일에도 같은 라이선스가 적용됩니다.
