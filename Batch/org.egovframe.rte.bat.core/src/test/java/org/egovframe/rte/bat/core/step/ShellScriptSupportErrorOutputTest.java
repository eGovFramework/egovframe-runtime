package org.egovframe.rte.bat.core.step;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.egovframe.rte.bat.core.operation.EgovBatchMdcListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * 표준 오류를 출력하는 명령의 종료와 로그 기록을 검증한다.
 */
@DisabledOnOs(OS.WINDOWS)
class ShellScriptSupportErrorOutputTest {

    @TempDir
    Path directory;

    @Test
    void largeErrorOutputDoesNotBlockTheCommand() throws Exception {
        // 1KB 씩 256줄 : 파이프 버퍼(64KB)를 넘는 크기
        String command = script("i=0\nwhile [ $i -lt 256 ]; do printf '%01023d\\n' $i >&2; i=$((i+1)); done\necho done\nexit 3\n");
        assertEquals(3, assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ShellScriptSupport.shellCmd(command, "UTF-8")));
    }

    @Test
    void errorOutputIsLoggedWithTheJobContext() throws Exception {
        List<String> lines = new CopyOnWriteArrayList<>();
        var appender = new AbstractAppender("shell-error-output", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                lines.add(event.getContextData().getValue(EgovBatchMdcListener.MDC_JOB_NAME) + ":" + event.getMessage().getFormattedMessage());
            }
        };
        var logger = (Logger) LogManager.getLogger(ShellScriptSupport.class);
        Level level = logger.getLevel();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
        try (var ignored = MDC.putCloseable(EgovBatchMdcListener.MDC_JOB_NAME, "settlement")) {
            assertEquals(1, ShellScriptSupport.shellCmd(script("echo '연결 실패' >&2\nexit 1\n"), "UTF-8"));
        } finally {
            logger.setLevel(level);
            logger.removeAppender(appender);
        }
        assertEquals(List.of("settlement:연결 실패"), lines);
    }

    @Test
    void backgroundProcessKeepingErrorOutputOpenDoesNotDelayTheCommand() throws Exception {
        String command = script("sleep 15 > /dev/null &\necho started\n");
        assertEquals(0, assertTimeoutPreemptively(Duration.ofSeconds(10), () -> ShellScriptSupport.shellCmd(command, "UTF-8")));
    }

    private String script(String body) throws Exception {
        return "sh " + Files.writeString(directory.resolve("command.sh"), body);
    }
}
