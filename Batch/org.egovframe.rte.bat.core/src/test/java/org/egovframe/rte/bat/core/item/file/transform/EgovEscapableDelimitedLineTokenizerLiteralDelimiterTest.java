package org.egovframe.rte.bat.core.item.file.transform;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 정규식에서 특별한 의미가 있는 문자를 구분자로 지정해도 문자 그대로 나누는지 검증한다.
 */
class EgovEscapableDelimitedLineTokenizerLiteralDelimiterTest {

    @Test
    void dotQuestionMarkAndBackslashSplitLiterally() {
        for (String delimiter : new String[]{".", "?", "\\"}) {
            var line = String.join(delimiter, "a", "\"b" + delimiter + "c\"", "", "d");
            assertEquals(List.of("a", "\"b" + delimiter + "c\"", "", "d"), tokenize(delimiter, line), delimiter);
        }
    }

    @Test
    void dotInLongerDelimiterMatchesOnlyDot() {
        assertEquals(List.of("a|xb", "c"), tokenize("|.", "a|xb|.c"));
        assertEquals(List.of("ax*b", "c"), tokenize(".*", "ax*b.*c"));
    }

    @Test
    void delimitersAlreadyWrittenAsEscapesKeepWorking() {
        Map.of("\\t", "\t", "\\.", ".", "\\?", "?", "\\\\", "\\", "\\u0001", "\u0001").forEach((setting, character) ->
                assertEquals(List.of("a", "b", "c"), tokenize(setting, String.join(character, "a", "b", "c")), setting));
    }

    private static List<String> tokenize(String delimiter, String line) {
        return new EgovEscapableDelimitedLineTokenizer(delimiter).doTokenize(line);
    }
}
