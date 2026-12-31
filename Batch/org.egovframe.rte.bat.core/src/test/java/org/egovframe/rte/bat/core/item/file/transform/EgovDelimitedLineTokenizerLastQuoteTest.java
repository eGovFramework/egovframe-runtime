/*
 * Copyright 2009-2026 MOIS(Ministry of the Interior and Safety).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.egovframe.rte.bat.core.item.file.transform;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EgovDelimitedLineTokenizerLastQuoteTest {

    @Test
    void lastQuotedFieldLosesItsQuotesLikeTheOthers() {
        assertTokens("\"a\",\"b\"", "a", "b");
        assertTokens("a,\"b\"", "a", "b");
        assertTokens("\"a\"", "a");
        assertTokens("\"a\",\"\"", "a", "");
        assertTokens("\"a,b\",\"c\"", "a,b", "c");
        assertTokens("\"a\", \"b\" ", "a", "b");
    }

    @Test
    void customDelimiterAndQuoteAreSupported() {
        var tokenizer = new EgovDelimitedLineTokenizer("||");
        tokenizer.setQuoteCharacter("'");
        assertEquals(List.of("a||b", "c"), tokenizer.doTokenize("'a||b'||'c'"));
    }

    @Test
    void quotesThatDoNotEncloseTheLastFieldAreKept() {
        assertTokens("a,5\"", "a", "5\"");
        assertTokens("a,5\"x\"", "a", "5\"x\"");
        assertTokens("a,\"b\"x", "a", "\"b\"x");
        assertTokens("a,\"b", "a", "\"b");
        assertTokens("a,\"", "a", "\"");
        assertTokens("a,\"x \"\"y\"\"\"", "a", "\"x \"\"y\"\"\"");
    }

    @Test
    void existingFieldsAreUnchanged() {
        assertTokens("\"a\",\"b,c\"", "a", "b,c");
        assertTokens("\"a\",b", "a", "b");
        assertTokens("a, b ", "a", " b ");
        assertTokens("\"a\",", "a", "");
    }

    private void assertTokens(String line, String... expected) {
        assertEquals(List.of(expected), new EgovDelimitedLineTokenizer().doTokenize(line));
    }

}
