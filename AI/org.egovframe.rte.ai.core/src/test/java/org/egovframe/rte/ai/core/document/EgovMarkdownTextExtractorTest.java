package org.egovframe.rte.ai.core.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Markdown 추출기 계약 테스트 — 본문·구조 메타데이터·빈 파일 제외·읽기 실패 예외.
 */
class EgovMarkdownTextExtractorTest {

	private final EgovMarkdownTextExtractor extractor = new EgovMarkdownTextExtractor();

	@Test
	@DisplayName("UTF-8 본문과 구조 메타데이터(헤더·코드블록·링크·이미지·줄 수)를 돌려준다")
	void extractsWithStructureMetadata(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("페이징 가이드.md");
		String content = "# 페이징\n\n본문 [링크](http://a) 와 ![그림](x.png)\n\n```java\nint a;\n```\n";
		Files.writeString(file, content, StandardCharsets.UTF_8);

		List<EgovExtractedDocument> documents = extractor.extract(file);

		assertEquals(1, documents.size());
		EgovExtractedDocument document = documents.get(0);
		assertEquals("md-페이징-가이드", document.id());
		assertEquals(content, document.text());
		assertEquals("markdown", document.metadata().get(EgovDocumentMetadata.TYPE));
		assertEquals("페이징 가이드.md", document.metadata().get(EgovDocumentMetadata.FILE_NAME));
		assertEquals(document.id(), document.metadata().get(EgovDocumentMetadata.ORIGINAL_ID));
		assertEquals(content.length(), document.metadata().get(EgovDocumentMetadata.CONTENT_LENGTH));
		assertEquals(true, document.metadata().get(EgovDocumentMetadata.HAS_HEADERS));
		assertEquals(true, document.metadata().get(EgovDocumentMetadata.HAS_CODE_BLOCKS));
		assertEquals(true, document.metadata().get(EgovDocumentMetadata.HAS_LINKS));
		assertEquals(true, document.metadata().get(EgovDocumentMetadata.HAS_IMAGES));
		assertEquals(8, document.metadata().get(EgovDocumentMetadata.LINE_COUNT));
		assertTrue(extractor.supports("A.MD"));
		assertTrue(!extractor.supports("a.txt"));
	}

	@Test
	@DisplayName("대괄호와 괄호가 반복되는 본문에서도 제한 시간 안에 링크·이미지를 판정합니다")
	void linkPatternsAreLinear(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("hostile.md");
		String content = "[".repeat(100_000) + "\n" + "![a](" + "b".repeat(200_000) + "\n" + "[x](".repeat(50_000);
		Files.writeString(file, content, StandardCharsets.UTF_8);
		List<EgovExtractedDocument> documents = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
				java.time.Duration.ofSeconds(3), () -> extractor.extract(file));
		assertEquals(false, documents.get(0).metadata().get(EgovDocumentMetadata.HAS_LINKS));
		assertEquals(false, documents.get(0).metadata().get(EgovDocumentMetadata.HAS_IMAGES));
	}

	@Test
	@DisplayName("링크와 이미지의 글자 수 한도에 보조 평면 문자도 한 글자로 반영합니다")
	void linkLengthLimits(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("length.md");
		String label = "가".repeat(511) + "𠀀";
		String url = "a".repeat(2047) + "𠀀";
		assertLinks(file, "![" + label + "](" + url + ")", true, true);
		assertLinks(file, "![" + label + "x](url)", false, false);
		assertLinks(file, "![text](" + url + "x)", false, false);
	}

	@Test
	@DisplayName("같은 줄의 첫 닫는 구분자로 링크를 판정하고 이미지는 링크에도 포함합니다")
	void linkDelimiters(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("links.md");
		assertLinks(file, "[]()", true, false);
		assertLinks(file, "![a[b](url) [다른 링크](x)", true, true);
		assertLinks(file, "![a]b](url)", false, false);
		assertLinks(file, "![a\nb](url) ![a](ur\nl)", false, false);
		assertLinks(file, "![a](url) " + "b".repeat(2049) + ")", true, true);
		assertLinks(file, "![" + "a".repeat(512) + "[x](url)", true, false);
	}

	private void assertLinks(Path file, String content, boolean links, boolean images) throws Exception {
		Files.writeString(file, content, StandardCharsets.UTF_8);
		EgovExtractedDocument document = extractor.extract(file).get(0);
		assertEquals(links, document.metadata().get(EgovDocumentMetadata.HAS_LINKS));
		assertEquals(images, document.metadata().get(EgovDocumentMetadata.HAS_IMAGES));
	}

	@Test
	@DisplayName("빈 파일은 결과가 없고 읽기 실패는 예외다")
	void emptyAndMissing(@TempDir Path dir) throws Exception {
		Path empty = dir.resolve("empty.md");
		Files.writeString(empty, "  \n", StandardCharsets.UTF_8);
		assertTrue(extractor.extract(empty).isEmpty());
		EgovExtractionException ex = assertThrows(EgovExtractionException.class, () -> extractor.extract(dir.resolve("missing.md")));
		assertTrue(ex.getCause() != null);
	}
}
