package org.egovframe.rte.fdl.filehandling;

import org.apache.commons.io.FileSystemUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.LineIterator;
import org.apache.commons.vfs2.*;
import org.apache.commons.vfs2.auth.StaticUserAuthenticator;
import org.apache.commons.vfs2.impl.DefaultFileSystemConfigBuilder;
import org.apache.commons.vfs2.impl.DefaultFileSystemManager;
import org.apache.commons.vfs2.provider.local.DefaultLocalFileProvider;
import org.egovframe.rte.fdl.filehandling.config.VfsFileSystemManagerFactory;
import org.egovframe.rte.fdl.logging.util.EgovResourceReleaser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = VfsFileSystemManagerFactory.class)
@SuppressWarnings("deprecation")
public class FilehandlingServiceTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(FilehandlingServiceTest.class);
    private String filename = "";
    private String text = "";
    private String tmppath = "";
    private String absoluteFilePath = "";

    @BeforeEach
    public void onSetUp() throws Exception {
        filename = "test.txt";
        text = "test입니다.";
        tmppath = "tmp";

        LOGGER.debug("System's temporary directory : {}", EgovFileUtil.getTmpDirectory());

        absoluteFilePath = EgovFileUtil.getTmpDirectory() + "/testing.txt";
        EgovFileUtil.cd(System.getProperty("user.dir"));
    }

    /**
     * 특정 위치에 파일을 생성하고 필요에 따라 생성한 파일을 캐싱한다.
     */
    @Test
    public void testCeateFile() throws Exception {
        FileSystemManager manager = VFS.getManager();
        FileObject baseDir = manager.resolveFile(System.getProperty("user.dir"));
        final FileObject file = manager.resolveFile(baseDir, "testfolder/file1.txt");

        // 모든 파일 삭제
        file.delete(Selectors.SELECT_FILES);
        assertFalse(file.exists());

        // 파일 생성
        file.createFile();
        assertTrue(file.exists());
    }

    /**
     * 특정 위치에 존재하는 파일에 접근하여 파일 내용을 수정한다.
     * 파일 위치는 절대 경로 또는 상대 경로 등 다양한 형식을 지원한다.
     */
    @Test
    public void testAccessFile() throws IOException {
        FileSystemManager manager = VFS.getManager();
        FileObject baseDir = manager.resolveFile(System.getProperty("user.dir"));
        FileObject file = manager.resolveFile(baseDir, "testfolder/file1.txt");

        // 모든 파일 삭제
        file.delete(Selectors.SELECT_FILES);
        assertFalse(file.exists());

        // 파일 생성
        file.createFile();
        assertTrue(file.exists());

        FileContent fileContent = file.getContent();
        assertEquals(0, fileContent.getSize());

        // 파일 쓰기
        String string = "test입니다.";
        OutputStream os = fileContent.getOutputStream();
        try {
            os.write(string.getBytes(StandardCharsets.UTF_8));
            os.flush();
        } finally {
            EgovResourceReleaser.close(os);
        }
        assertNotSame(0, fileContent.getSize());

        // 파일 읽기
        StringBuilder sb = new StringBuilder();
        FileObject writtenFile = manager.resolveFile(baseDir, "testfolder/file1.txt");
        FileContent writtenContents = writtenFile.getContent();
        try (
            InputStream is = writtenContents.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))
        ) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }

        assertEquals(string, sb.toString());
    }

    /**
     * 캐싱 기능을 사용하여, 생성하거나 수정할 파일을 메모리 상에 로딩함으로써
     * 파일 접근 시에 소요되는 시간을 단축한다.
     */
    @Test
    public void testCaching() throws IOException {
        String path = FilehandlingServiceTest.class.getResource("").getPath();
        String testFolder = path + "/testfolder";
        FileSystemManager manager = VFS.getManager();
        FileObject scratchFolder = manager.resolveFile(testFolder);

        // testfolder 내의 모든 파일 삭제
        scratchFolder.delete(Selectors.EXCLUDE_SELF);

        FileObject file = manager.resolveFile(path + "/testfolder/dummy.txt");
        file.createFile();

        // 캐싱 Manager 생성
        DefaultFileSystemManager fs = new DefaultFileSystemManager();
        fs.setFilesCache(manager.getFilesCache());
        if (!fs.hasProvider("file")) {
            fs.addProvider("file", new DefaultLocalFileProvider());
        }
        fs.setCacheStrategy(CacheStrategy.ON_RESOLVE);
        fs.init();

        // 캐싱 객체 생성
        FileObject foBase2 = fs.resolveFile(testFolder);
        LOGGER.debug("## scratchFolder.getName().getPath() : {}", scratchFolder.getName().getPath());
        FileObject cachedFolder = foBase2.resolveFile(scratchFolder.getName().getPath());

        // 파일이 존재하지 않음
        FileObject[] fos = cachedFolder.getChildren();
        assertFalse(contains(fos, "file1.txt"));

        // 파일생성
        scratchFolder.resolveFile("file1.txt").createFile();

        // 파일 존재, cachedFolder 에는 파일이 존재하지 않음
        fos = cachedFolder.getChildren();
        assertFalse(contains(fos, "file1.txt"));

        // 새로고침
        cachedFolder.refresh();

        // 파일 존재
        fos = cachedFolder.getChildren();
        assertTrue(contains(fos, "file1.txt"));
    }

    /**
     * 파일 생성 테스트.
     */
    @Test
    public void testWriteFile() throws IOException {
        if (EgovFileUtil.isExistsFile(filename)) {
            EgovFileUtil.delete(new File(filename));
        }

        EgovFileUtil.writeFile(filename, text, "UTF-8");
        assertTrue(EgovFileUtil.isExistsFile(filename));
    }

    /**
     * 파일 생성 테스트.
     */
    @Test
    public void testWriteFileWithAbsolutePath() throws IOException {
        if (EgovFileUtil.isExistsFile(absoluteFilePath)) {
            EgovFileUtil.delete(new File(absoluteFilePath));
        }

        // absoluteFilePath는 java.io.tmpdir 기반 신뢰 경로 — File 오버로드 사용
        EgovFileUtil.writeFile(new File(absoluteFilePath), text, "UTF-8");
        assertTrue(EgovFileUtil.isExistsFile(absoluteFilePath));
    }

    /**
     * 파일 읽기 테스트.
     */
    @Test
    public void testReadFile() throws IOException {
        if (!EgovFileUtil.isExistsFile(filename)) {
            EgovFileUtil.writeFile(filename, text, "UTF-8");
        }
        assertEquals(EgovFileUtil.readFile(new File(filename), "UTF-8"), text);

        List<String> lines = FileUtils.readLines(new File(filename), "UTF-8");
        String string = lines.get(0);
        assertEquals(text, string);
    }

    /**
     * 파일 읽기 테스트.
     */
    @Test
    public void testReadFileWithAbsolutePath() throws IOException {
        if (!EgovFileUtil.isExistsFile(absoluteFilePath)) {
            // absoluteFilePath는 java.io.tmpdir 기반 신뢰 경로 — File 오버로드 사용
        EgovFileUtil.writeFile(new File(absoluteFilePath), text, "UTF-8");
        }
        assertEquals(EgovFileUtil.readFile(new File(absoluteFilePath), "UTF-8"), text);

        List<String> lines = FileUtils.readLines(new File(absoluteFilePath), "UTF-8");
        String string = lines.get(0);
        assertEquals(text, string);
    }

    /**
     * 빈 파일 읽기 테스트. 내용이 없는 파일은 빈 문자열을 반환해야 한다.
     */
    @Test
    public void testReadEmptyFile() throws IOException {
        String emptyPath = tmppath + "/empty.txt";
        EgovFileUtil.writeFile(emptyPath, "", "UTF-8");
        assertEquals("", EgovFileUtil.readFile(new File(emptyPath), "UTF-8"));
    }

    /**
     * 여러 줄 파일 읽기 테스트. 원본의 개행이 보존되어야 한다.
     */
    @Test
    public void testReadMultiLineFilePreservesLineSeparator() throws IOException {
        String multiPath = tmppath + "/multiline.txt";
        EgovFileUtil.writeFile(multiPath, "line1\nline2\nline3", "UTF-8");
        assertEquals("line1\nline2\nline3", EgovFileUtil.readFile(new File(multiPath), "UTF-8"));
    }

    /**
     * 플랫폼 기본 문자셋으로 표현할 수 있는 문자열은 그대로 읽혀야 한다.
     */
    @Test
    public void testReadFileWithDefaultCharset(@TempDir Path tempDir) throws IOException {
        Charset charset = Charset.defaultCharset();
        CharsetEncoder encoder = charset.newEncoder();
        String content = "행정안전부 표준프레임워크";
        if (!encoder.canEncode(content)) {
            content = encoder.canEncode("café") ? "café" : "eGovFrame";
        }

        Path file = Files.writeString(tempDir.resolve("default.txt"), content, charset);
        assertEquals(content, EgovFileUtil.readFile(file.toFile()));
    }

    /**
     * 빈 파일 읽기 테스트. 내용이 없는 파일은 두 오버로드 모두 빈 문자열을 반환해야 한다.
     */
    @Test
    public void testReadEmptyFileWithDefaultCharsetAndEncoding() throws IOException {
        File file = new File(EgovFileUtil.getTmpDirectory() + "/read-empty.txt");

        try {
            Files.write(file.toPath(), new byte[0]);

            assertEquals("", EgovFileUtil.readFile(file));
            assertEquals("", EgovFileUtil.readFile(file, "UTF-8"));
        } finally {
            if (file.exists()) {
                EgovFileUtil.delete(file);
            }
        }
    }

    /**
     * 파일 읽기 테스트. 지정 인코딩으로 읽을 때 LF 개행은 보존되어야 한다.
     */
    @Test
    public void testReadFileWithEncodingPreservesLf() throws IOException {
        File file = new File(EgovFileUtil.getTmpDirectory() + "/read-utf8-lf.txt");
        String content = "첫째 줄\n둘째 줄\n셋째 줄\n";

        try {
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));

            assertEquals(content, EgovFileUtil.readFile(file, "UTF-8"));
        } finally {
            if (file.exists()) {
                EgovFileUtil.delete(file);
            }
        }
    }

    /**
     * 파일 읽기 테스트. 지정 인코딩으로 읽을 때 CRLF 개행은 보존되어야 한다.
     */
    @Test
    public void testReadFileWithEncodingPreservesCrLf() throws IOException {
        File file = new File(EgovFileUtil.getTmpDirectory() + "/read-utf8-crlf.txt");
        String content = "a\r\nb\r\n";

        try {
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));

            assertEquals(content, EgovFileUtil.readFile(file, "UTF-8"));
        } finally {
            if (file.exists()) {
                EgovFileUtil.delete(file);
            }
        }
    }

    /**
     * 파일 읽기 테스트. EUC-KR로 쓴 파일은 지정 인코딩으로 그대로 읽혀야 한다.
     */
    @Test
    public void testReadFileWithEucKrEncoding() throws IOException {
        File file = new File(EgovFileUtil.getTmpDirectory() + "/read-euc-kr.txt");
        String content = "한글\nEUC-KR\n";

        try {
            Files.write(file.toPath(), content.getBytes(Charset.forName("EUC-KR")));

            assertEquals(content, EgovFileUtil.readFile(file, "EUC-KR"));
        } finally {
            if (file.exists()) {
                EgovFileUtil.delete(file);
            }
        }
    }

    /**
     * 파일 읽기 테스트. 잘못된 UTF-8 바이트 시퀀스는 종전과 같이 대체 문자로 처리되어야 한다.
     */
    @Test
    public void testReadFileWithInvalidUtf8BytesReplacesMalformedInput() throws IOException {
        File file = new File(EgovFileUtil.getTmpDirectory() + "/read-invalid-utf8.txt");

        try {
            Files.write(file.toPath(), new byte[]{(byte) 0xC3, (byte) 0x28});

            assertEquals("�(", EgovFileUtil.readFile(file, "UTF-8"));
        } finally {
            if (file.exists()) {
                EgovFileUtil.delete(file);
            }
        }
    }

    /**
     * 파일 복사 테스트.
     */
    @Test
    public void testCp() throws IOException {
        if (!EgovFileUtil.isExistsFile(filename)) {
            EgovFileUtil.writeFile(filename, text, "UTF-8");
        }

        EgovFileUtil.cp(filename, tmppath + "/test2.txt");

        assertEquals(
                EgovFileUtil.readFile(new File(filename), "UTF-8"),
                EgovFileUtil.readFile(new File(tmppath + "/test2.txt"), "UTF-8")
        );
    }

    /**
     * 파일 복사 테스트.
     */
    @Test
    public void testCpWithAbsolutePath() throws IOException {
        if (!EgovFileUtil.isExistsFile(absoluteFilePath)) {
            // absoluteFilePath는 java.io.tmpdir 기반 신뢰 경로 — File 오버로드 사용
        EgovFileUtil.writeFile(new File(absoluteFilePath), text, "UTF-8");
        }

        EgovFileUtil.cp(absoluteFilePath, tmppath + "/" + filename);

        assertEquals(
                EgovFileUtil.readFile(new File(absoluteFilePath), "UTF-8"),
                EgovFileUtil.readFile(new File(tmppath + "/" + filename), "UTF-8")
        );
    }

    /**
     * 파일 이동 테스트.
     */
    @Test
    public void testMv() throws IOException {
        EgovFileUtil.writeFile(tmppath + "/" + filename, text, "UTF-8");

        EgovFileUtil.mv(tmppath + "/" + filename, tmppath + "/movedfile.txt");

        assertEquals(text, EgovFileUtil.readFile(new File(tmppath + "/movedfile.txt"), "UTF-8"));
    }

    /**
     * 파일 터치 테스트.
     */
    @Test
    public void testTouch() throws IOException {
        String path = tmppath + "/movedfile.txt";

        if (!EgovFileUtil.isExistsFile(path)) {
            EgovFileUtil.writeFile(path, text, "UTF-8");
        }

        FileObject file = EgovFileUtil.getFileObject(path);
        long lastModifyTime = file.getContent().getLastModifiedTime();

        // touch()로 설정되는 시간이 이전과 다르도록 짧은 대기
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Interrupted while sleeping");
        }
        long setTime = EgovFileUtil.touch(path);

        assertNotEquals(lastModifyTime, setTime);
    }

    /**
     * 파일 확장자 처리 테스트.
     */
    @Test
    public void testGetFileExtension() {
        assertTrue(EgovFileUtil.isExistsFile(filename));
        assertEquals(EgovFileUtil.getFileExtension(filename), "txt");
    }

    /**
     * 파일 존재 유무 테스트.
     */
    @Test
    public void testIsExistsFile() {
        assertTrue(EgovFileUtil.isExistsFile(filename));
    }

    /**
     * 파일명 확인 테스트.
     */
    @Test
    public void testStripFilename() {
        assertTrue(EgovFileUtil.isExistsFile(filename));
        assertEquals("test", EgovFileUtil.stripFilename(filename));
    }

    /**
     * 파일 삭제 테스트.
     */
    @Test
    public void testRm() throws IOException {
        String tmptarget = tmppath;
        if (!EgovFileUtil.isExistsFile(tmptarget)) {
            EgovFileUtil.writeFile(tmptarget, text);
        }

        int result = EgovFileUtil.rm(tmptarget);

        assertTrue(result > 0);
        assertFalse(EgovFileUtil.isExistsFile(tmptarget));
    }

    /**
     * 디렉토리 변경 테스트.
     */
    @Test
    public void testCd() throws IOException {
        String path = tmppath;
        FileName foldername = EgovFileUtil.getFileObject(path).getName();
        String targetUri = foldername.getURI();
        EgovFileUtil.cd("");

        String uri = EgovFileUtil.pwd().getURI();
        assertNotEquals(targetUri, uri);

        EgovFileUtil.cd(targetUri);
        uri = EgovFileUtil.pwd().getURI();
        LOGGER.debug("EgovFileUtil.pwd().getURI() : {}", uri);
        LOGGER.debug("foldername.getURI() : {}", foldername.getURI());
        assertEquals(targetUri, uri);
    }

    /**
     * Stream 테스트.
     */
    @Test
    public void testIOUtils() throws IOException {
        InputStream in = new URL("https://commons.apache.org/").openStream();
        try {
            assertNotEquals("", IOUtils.toString(in, StandardCharsets.UTF_8));
        } finally {
            IOUtils.closeQuietly(in);
        }
    }

    /**
     * FileSystemUtils 테스트.
     */
    @Test
    public void testFileSystemUtils() throws IOException {
        long freeSpace = FileSystemUtils.freeSpaceKb("/");
        assertTrue(freeSpace > 0);
    }

    /**
     * GREP 테스트.
     */
    @Test
    public void testGrep() throws IOException {
        String[] search = {"abcdefg", "efghijklmn", "12", "3"};
        List<String> lists = EgovFileUtil.grep(search, "\\d{1,2}");
        for (Iterator<String> it = lists.iterator(); it.hasNext(); ) {
            LOGGER.debug(it.next());
        }

        lists = EgovFileUtil.grep(new File("pom.xml"), "org.egovframe.rte");
        for (Iterator<String> it = lists.iterator(); it.hasNext(); ) {
            LOGGER.debug(it.next());
        }
    }

    /**
     * Line iterator 테스트.
     */
    @Test
    public void testLineIterator() throws IOException {
        String[] string = {
                "line one",
                "line two",
                "line three",
                "line four",
                "line five"
        };

        URL fixtureUrl = FilehandlingServiceTest.class.getResource("lineIteratorFixture.txt");
        assertNotNull(fixtureUrl, "테스트 픽스처 파일을 찾을 수 없습니다: lineIteratorFixture.txt");
        File file = new File(fixtureUrl.getFile());
        LineIterator it = FileUtils.lineIterator(file, "UTF-8");

        try {
            for (int i = 0; i < string.length; i++) {
                String line = it.nextLine();
                assertEquals(string[i], line);
            }
        } finally {
            LineIterator.closeQuietly(it);
        }
    }

    @Test
    public void testUserAuthentication() throws IOException {
        StaticUserAuthenticator auth = new StaticUserAuthenticator(null, "username", "password");
        FileSystemOptions opts = new FileSystemOptions();
        DefaultFileSystemConfigBuilder.getInstance().setUserAuthenticator(opts, auth);

        FileSystemManager manager = VFS.getManager();
        FileObject baseDir = manager.resolveFile(System.getProperty("user.dir"));
        FileObject file = manager.resolveFile(baseDir, "testfolder/file1.txt");
        FileObject fo = manager.resolveFile(file.getURL().toExternalForm(), opts);
        fo.createFile();
    }

    @Test
    public void testCaching1() throws IOException {
        String testFolder = FilehandlingServiceTest.class.getResource(".").getPath();
        LOGGER.debug("testFolder = {}", testFolder);
        FileSystemManager manager = VFS.getManager();
        // testFolder는 클래스 리소스 경로 기반 신뢰 절대경로 — File 오버로드 사용
        EgovFileUtil.writeFile(new File(testFolder, "file1.txt"), text, "UTF-8");

        /*
         * 캐싱 Manager 생성
         * CacheStrategy.MANUAL : Deal with cached data manually. Call FileObject.refresh() to refresh the object data.
         * CacheStrategy.ON_RESOLVE : Refresh the data every time you request a file from FileSystemManager.resolveFile
         * CacheStrategy.ON_CALL : Refresh the data every time you call a method on the fileObject.
         * 	You'll use this only if you really need the latest info as this setting is a major performance loss.
         */
        DefaultFileSystemManager fs = new DefaultFileSystemManager();
        fs.setFilesCache(manager.getFilesCache());
        if (!fs.hasProvider("file")) {
            fs.addProvider("file", new DefaultLocalFileProvider());
        }
        fs.setCacheStrategy(CacheStrategy.ON_RESOLVE);
        fs.init();

        // 캐싱 객체 생성
        FileObject cachedFile = fs.toFileObject(new File(testFolder + "/file1.txt"));
        FilesCache filesCache = fs.getFilesCache();
        filesCache.putFile(cachedFile);
        FileObject obj = filesCache.getFile(cachedFile.getFileSystem(), cachedFile.getName());

        EgovFileUtil.delete(new File(testFolder + "/file1.txt"));
        LOGGER.debug("### FilehandlingServiceTest testCaching1 File is {}", obj.exists());

        fs.close();
    }

    @Test
    public void testCaching3() throws IOException {
        FileSystemManager manager = VFS.getManager();
        String testFolder = FilehandlingServiceTest.class.getResource(".").getPath();
        FileObject scratchFolder = manager.resolveFile(testFolder + "/testfolder");

        // releaseable
        FileObject dir1 = scratchFolder.resolveFile("file1.txt");

        // avoid cache removal
        FileObject dir2 = scratchFolder.resolveFile("file2.txt");
        dir2.getContent();

        // check if the cache still holds the right instance
        FileObject dir22 = scratchFolder.resolveFile("file2.txt");
        assertSame(dir2, dir22);
    }

    private boolean contains(FileObject[] fos, String string) {
        for (FileObject fo : fos) {
            if (string.equals(fo.getName().getBaseName())) {
                LOGGER.debug("# {}", string);
                return true;
            }
        }
        LOGGER.debug("# {} should be seen", string);
        return false;
    }
}
