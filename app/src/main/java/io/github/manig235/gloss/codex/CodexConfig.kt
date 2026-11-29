package io.github.manig235.gloss.codex

import java.io.File

/**
 * CODEX_HOME의 config.toml. 앱이 실행마다 덮어쓴다. 키는 고정한 Codex(rust-v0.170.0) 소스의 config/features 스키마에서 확인했다.
 *
 * Gloss의 Codex는 "문단 → JSON"만 한다. 도구가 필요 없으므로 셸·웹 검색·커넥터·MCP·이미지·하위 에이전트를 모두 끈다.
 * 기사 본문은 신뢰하지 않는 데이터라, 그 안의 문구가 어떤 도구도 건드리지 못하게 하는 것이 목적이다.
 */
object CodexConfig {

    /** 프로젝트 설정·CLI 기본값보다 앞서도록 명령줄에도 같은 값을 준다. */
    fun secureArgs(args: List<String>): List<String> = args + listOf(
        "-c", "cli_auth_credentials_store=\"ephemeral\"",
        "-c", "web_search=\"disabled\"",
    )

    fun write(codexHome: File) {
        File(codexHome, "config.toml").writeText(toml())
        // 전역 지침은 쓰지 않는다(요청마다 developerInstructions로 준다). 예전 파일이 남아 있으면 지운다.
        File(codexHome, "AGENTS.md").delete()
    }

    fun toml(): String = buildString {
        appendLine("web_search = \"disabled\"")
        // ChatGPT 인증정보는 앱의 Keystore 저장소가 관리하고 Codex는 메모리에서만 쓴다(auth.json을 만들지 않는다).
        appendLine("cli_auth_credentials_store = \"ephemeral\"")
        appendLine()
        appendLine("[features]")
        // ChatGPT 계정 커넥터(codex_apps: Gmail 등)가 자동으로 붙는 것을 막는다.
        appendLine("apps = false")
        appendLine("plugins = false")
        // 셸·명령 실행·이미지 보기 도구를 끈다. 인증 파일·환경변수를 읽을 길을 없앤다.
        appendLine("shell_tool = false")
        appendLine("unified_exec = false")
        appendLine("view_image = false")
        appendLine("image_generation = false")
        appendLine("memories = false")
        appendLine("sleep_tool = false")
        appendLine()
        // 하위 에이전트 도구(features.multi_agent는 0.170에서 deprecated → [agents].enabled).
        appendLine("[agents]")
        appendLine("enabled = false")
        appendLine()
        appendLine("[shell_environment_policy]")
        appendLine("inherit = \"none\"")
        appendLine()
        // 사용 통계·피드백 업로드·지표 내보내기를 끈다(버전이 바뀌어도 꺼진 채로 있게 명시).
        appendLine("[analytics]")
        appendLine("enabled = false")
        appendLine()
        appendLine("[feedback]")
        appendLine("enabled = false")
        appendLine()
        appendLine("[otel]")
        appendLine("metrics_exporter = \"none\"")
        // MCP 서버 항목은 두지 않는다([mcp_servers] 없음).
    }
}
