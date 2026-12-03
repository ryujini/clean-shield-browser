pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // v2.3.2: VPNGate 서버가 쓰는 구형 암호(AES-128-CBC·SHA1)를 협상하도록 고친
        // OpenVPN 3 엔진(`io.github.tim06:openvpn:1.1.3-jini.1`)을 저장소 안에서 받습니다.
        // 고친 곳은 OpenVPNThreadv3.java 의 설정 두 줄뿐이고, 만드는 방법은
        // tools/openvpn-legacy/README.md 에 적어 두었습니다.
        maven { url = uri("local-maven") }
        google()
        mavenCentral()
    }
}

rootProject.name = "clean-shield-browser"
include(":app")
