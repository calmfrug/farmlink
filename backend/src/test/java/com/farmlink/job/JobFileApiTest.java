package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.job.dto.JobInputRules;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.TestImages;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobFileApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession other;

  @BeforeEach
  void setUp() throws Exception {
    emptyUploadDir();
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    other = login("other@farm.com");
  }

  @Test
  @DisplayName("[JOB-02] 본인 OPEN 공고에 png 사진을 올리면 201 JobFileItem이고 디스크와 job_post_file에 저장된다")
  void uploadsPng() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.png", ImageBytes.PNG)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").isNumber())
        .andExpect(jsonPath("$.originalName").value("a.png"))
        .andExpect(jsonPath("$.contentType").value("image/png"))
        .andExpect(jsonPath("$.sizeBytes").value(ImageBytes.PNG.length));

    assertThat(filesOf(id)).isEqualTo(1);
    String storedName =
        jdbc.queryForObject(
            "SELECT stored_name FROM job_post_file WHERE job_post_id = ?", String.class, id);
    assertThat(Files.readAllBytes(UPLOAD_DIR.resolve(storedName))).isEqualTo(ImageBytes.PNG);
  }

  @Test
  @DisplayName(
      "[JOB-02] 확장자 JPEG인 정상 JPEG 파일을 요청 Content-Type image/png로 올리면 201이고 content_type은 image/jpeg다")
  void contentTypeComesFromSignature() throws Exception {
    long id = job("OPEN");

    mockMvc
        .perform(
            withToken(
                    multipart("/api/jobs/{id}/files", id)
                        .file(
                            new MockMultipartFile(
                                "file", "photo.JPEG", "image/png", ImageBytes.JPEG)))
                .session(poster))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.contentType").value("image/jpeg"));

    assertThat(
            jdbc.queryForObject(
                "SELECT content_type FROM job_post_file WHERE job_post_id = ?", String.class, id))
        .isEqualTo("image/jpeg");
  }

  @Test
  @DisplayName("[JOB-02] webp 파일을 올리면 400 FILE_INVALID다")
  void rejectsWebp() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.webp", ImageBytes.WEBP)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));
  }

  @Test
  @DisplayName("[JOB-02] gif 파일을 올리면 400 FILE_INVALID다")
  void rejectsGif() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.gif", ImageBytes.GIF)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));
    assertThat(filesOf(id)).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 확장자는 jpg이고 시그니처가 png인 파일을 올리면 400 FILE_INVALID다")
  void rejectsPngSignatureWithJpgName() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.jpg", ImageBytes.PNG)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));
  }

  @Test
  @DisplayName("[JOB-02] 확장자는 jpg이고 내용이 텍스트인 파일을 올리면 400 FILE_INVALID다")
  void rejectsTextWithJpgName() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.jpg", ImageBytes.TEXT)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));
  }

  @Test
  @DisplayName("[JOB-02] 빈 파일을 올리면 400 FILE_INVALID다")
  void rejectsEmptyFile() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.png", new byte[0])
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));
  }

  @Test
  @DisplayName("[JOB-02] 사진 5장이 있는 공고에 6장째를 올리면 400 FILE_INVALID이고 디스크에 새 파일이 생기지 않는다")
  void rejectsSixthPhoto() throws Exception {
    long id = job("OPEN");
    for (int i = 0; i < 5; i++) {
      upload(id, poster, "p" + i + ".png", ImageBytes.PNG).andExpect(status().isCreated());
    }
    assertThat(diskFiles()).isEqualTo(5);

    upload(id, poster, "p5.png", ImageBytes.PNG)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));

    assertThat(filesOf(id)).isEqualTo(5);
    assertThat(diskFiles()).isEqualTo(5);
  }

  @Test
  @DisplayName("[JOB-02] 다른 회원의 OPEN 공고에 올리면 403 FORBIDDEN이고 validate를 부르지 않는다")
  void otherMembersOpenJobIsForbidden() throws Exception {
    long id = job("OPEN");

    upload(id, other, "a.png", ImageBytes.PNG)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    verify(fileStorage, never()).validate(any());
  }

  @Test
  @DisplayName("[JOB-02] (D12) 다른 회원의 HIDDEN 공고에 올리면 404 NOT_FOUND다")
  void otherMembersHiddenJobIsNotFound() throws Exception {
    long id = job("HIDDEN");

    upload(id, other, "a.png", ImageBytes.PNG)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] 작성자가 SUSPENDED인 OPEN 공고에 다른 회원이 올리면 404 NOT_FOUND다")
  void suspendedPostersOpenJobIsNotFound() throws Exception {
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    long id = JobFixture.insert(jdbc, suspended, "OPEN", created(), List.of(today.plusDays(10)));

    upload(id, other, "a.png", ImageBytes.PNG)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] 없는 공고에 올리면 404 NOT_FOUND이고 validate를 부르지 않는다")
  void missingJobIsNotFound() throws Exception {
    upload(Long.MAX_VALUE, poster, "a.png", ImageBytes.PNG)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    verify(fileStorage, never()).validate(any());
  }

  @Test
  @DisplayName("[JOB-02] 진행 중 지원이 없는 OPEN 공고에 사진을 올리면 상태는 OPEN 그대로다")
  void uploadToOpenJobKeepsOpen() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "a.png", ImageBytes.PNG).andExpect(status().isCreated());

    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[JOB-02] HIDDEN 공고에 작성자가 사진을 올리면 409 INVALID_STATE이고 사진이 늘지 않는다")
  void uploadToHiddenJobIsConflict() throws Exception {
    long id = job("HIDDEN");

    upload(id, poster, "a.png", ImageBytes.PNG)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(filesOf(id)).isZero();
    assertThat(statusOf(id)).isEqualTo("HIDDEN");
    verify(fileStorage, never()).validate(any());
  }

  @Test
  @DisplayName("[JOB-02] 다른 회원의 CLOSED 공고에 gif 파일을 올리면 403 FORBIDDEN이다(권한이 상태·파일 검사보다 먼저)")
  void permissionBeforeStateAndFile() throws Exception {
    long id = job("CLOSED");

    upload(id, other, "a.gif", ImageBytes.GIF)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[JOB-02] 본인 CLOSED 공고에 gif 파일을 올리면 409 INVALID_STATE다(상태가 파일 검사보다 먼저)")
  void stateBeforeFile() throws Exception {
    long id = job("CLOSED");

    upload(id, poster, "a.gif", ImageBytes.GIF)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName("[JOB-02] 사진 1장을 작성자가 삭제하면 204이고 행이 지워진다")
  void deletesRow() throws Exception {
    long id = job("OPEN");
    long fileId = JobFixture.insertFile(jdbc, id, UUID.randomUUID().toString());

    deleteFile(id, fileId, poster).andExpect(status().isNoContent());

    assertThat(filesOf(id)).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 다른 공고의 fileId로 삭제하면 404 NOT_FOUND다")
  void deleteOfOtherJobsFileIsNotFound() throws Exception {
    long id = job("OPEN");
    long otherJob = job("OPEN");
    long fileId = JobFixture.insertFile(jdbc, otherJob, UUID.randomUUID().toString());

    deleteFile(id, fileId, poster)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(filesOf(otherJob)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] OPEN 공고의 사진을 비로그인이 조회하면 200이고 Content-Type이 저장한 형식이다")
  void anonymousReadsOpenJobsFile() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);

    mockMvc
        .perform(get("/api/files/{id}", fileId))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "image/png"))
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] 사진 200 응답은 private, no-cache와 파일 id-바이트 수 ETag를 보낸다")
  void fileResponseHasCacheHeadersAndEtag() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "private, no-cache"))
            .andExpect(header().string("ETag", etag))
            .andExpect(header().doesNotExist("Expires"))
            .andExpect(header().doesNotExist("Pragma"))
            .andReturn();

    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName("[JOB-02] 썸네일 200 응답은 private, max-age=300과 썸네일 바이트 수 ETag를 보낸다")
  void thumbnailResponseHasCacheHeadersAndEtag() throws Exception {
    long id = job("OPEN");
    long fileId = storedPngWithThumbnail(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "private, max-age=300"))
        .andExpect(header().string("ETag", etag))
        .andExpect(header().doesNotExist("Expires"))
        .andExpect(header().doesNotExist("Pragma"));
  }

  @Test
  @DisplayName("[JOB-02] 같은 ETag로 사진을 다시 요청하면 304이고 본문이 비어 있다")
  void matchingIfNoneMatchReturns304WithEmptyBody() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("If-None-Match", etag))
            .andExpect(status().isNotModified())
            .andExpect(header().string("Cache-Control", "private, no-cache"))
            .andExpect(header().string("ETag", etag))
            .andExpect(header().doesNotExist("Expires"))
            .andExpect(header().doesNotExist("Pragma"))
            .andExpect(content().string(""))
            .andReturn();

    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName("[JOB-02] 같은 ETag로 썸네일을 다시 요청하면 304이고 본문이 비어 있다")
  void matchingThumbnailIfNoneMatchReturns304() throws Exception {
    long id = job("OPEN");
    long fileId = storedPngWithThumbnail(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).header("If-None-Match", etag))
        .andExpect(status().isNotModified())
        .andExpect(header().string("Cache-Control", "private, max-age=300"))
        .andExpect(header().string("ETag", etag))
        .andExpect(content().string(""));
  }

  @Test
  @DisplayName("[JOB-02] 다른 ETag로 사진을 요청하면 200과 본문을 보낸다")
  void differentIfNoneMatchReturns200() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);

    mockMvc
        .perform(get("/api/files/{id}", fileId).header("If-None-Match", "\"wrong\""))
        .andExpect(status().isOk())
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] 공고가 HIDDEN이 된 뒤 맞는 ETag로 비로그인이 요청하면 404 NOT_FOUND다")
  void hiddenFileWithMatchingEtagReturns404() throws Exception {
    long id = job("HIDDEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";

    mockMvc
        .perform(get("/api/files/{id}", fileId).header("If-None-Match", etag))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(header().doesNotExist("ETag"));
  }

  @Test
  @DisplayName("[JOB-02] 썸네일이 없어 원본을 주던 주소에 썸네일이 생기면 ETag가 달라진다")
  void thumbnailCreatedLaterChangesEtag() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String originalEtag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", originalEtag));
    byte[] thumbnail = new byte[] {1, 2, 3, 4, 5};
    Files.write(UPLOAD_DIR.resolve(storedNameOf(id) + "-thumb"), thumbnail);

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).header("If-None-Match", originalEtag))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"" + fileId + "-" + thumbnail.length + "\""))
        .andExpect(content().bytes(thumbnail));
  }

  @Test
  @DisplayName("[JOB-02] 304 응답에서 JobService가 연 InputStream이 닫힌다")
  void notModifiedClosesOpenedStream() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String storedName = storedNameOf(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    doAnswer(invocation ->
            new FileSystemResource(UPLOAD_DIR.resolve(storedName)) {
              @Override
              public InputStream getInputStream() throws IOException {
                return new FilterInputStream(super.getInputStream()) {
                  @Override
                  public void close() throws IOException {
                    closed.set(true);
                    super.close();
                  }
                };
              }
            })
        .when(fileStorage)
        .load(any());

    mockMvc
        .perform(get("/api/files/{id}", fileId).header("If-None-Match", etag))
        .andExpect(status().isNotModified());

    assertThat(closed.get()).isTrue();
  }

  @Test
  @DisplayName("[JOB-02] 쉼표 없이 공백으로 이어 붙인 If-None-Match에도 연 스트림을 닫고 헤더는 하나씩이다")
  void spaceSeparatedIfNoneMatchClosesStreamWithSingleHeaders() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    wrapLoadedResourceInClosable(id, closed);

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("If-None-Match", etag + " \"other\""))
            .andReturn();

    assertThat(result.getResponse().getStatus()).isIn(200, 304);
    assertThat(closed.get()).isTrue();
    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName("[JOB-02] 접두사가 붙은 If-None-Match에도 연 스트림을 닫고 헤더는 하나씩이다")
  void prefixedIfNoneMatchClosesStreamWithSingleHeaders() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    wrapLoadedResourceInClosable(id, closed);

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("If-None-Match", "x" + etag))
            .andReturn();

    assertThat(result.getResponse().getStatus()).isIn(200, 304);
    assertThat(closed.get()).isTrue();
    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName("[JOB-02] W/ 붙은 If-None-Match는 304이고 연 스트림을 닫으며 헤더는 하나씩이다")
  void weakIfNoneMatchReturns304WithSingleHeaders() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    wrapLoadedResourceInClosable(id, closed);

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("If-None-Match", "W/" + etag))
            .andExpect(status().isNotModified())
            .andReturn();

    assertThat(closed.get()).isTrue();
    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName("[JOB-02] 쉼표로 나눈 If-None-Match는 304이고 연 스트림을 닫으며 헤더는 하나씩이다")
  void commaSeparatedIfNoneMatchReturns304WithSingleHeaders() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    wrapLoadedResourceInClosable(id, closed);

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("If-None-Match", "\"other\", " + etag))
            .andExpect(status().isNotModified())
            .andReturn();

    assertThat(closed.get()).isTrue();
    assertSingleCacheHeaders(result, etag);
  }

  @Test
  @DisplayName(
      "[JOB-02] nginx가 X-Photo-Accel을 보낸 사진 요청은 본문 없이 X-Accel-Redirect로 저장 이름을 주고 연 스트림을 닫는다")
  void proxiedFileIsHandedToNginx() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    String etag = "\"" + fileId + "-" + ImageBytes.PNG.length + "\"";
    AtomicBoolean closed = new AtomicBoolean(false);
    wrapLoadedResourceInClosable(id, closed);

    MvcResult result =
        mockMvc
            .perform(get("/api/files/{id}", fileId).header("X-Photo-Accel", "on"))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Accel-Redirect", "/internal/photos/" + storedNameOf(id)))
            .andExpect(header().string("Content-Type", "image/png"))
            .andExpect(content().string(""))
            .andReturn();

    assertSingleCacheHeaders(result, etag);
    assertThat(closed.get()).isTrue();
  }

  @Test
  @DisplayName("[JOB-02] nginx를 거친 썸네일 요청은 썸네일 이름을, 썸네일이 없으면 원본 이름을 X-Accel-Redirect로 준다")
  void proxiedThumbnailIsHandedToNginx() throws Exception {
    long id = job("OPEN");
    long withThumbnail = storedPngWithThumbnail(id);
    String thumbnailName = storedNameOf(id) + "-thumb";
    long otherId = job("OPEN");
    long withoutThumbnail = storedPng(otherId);

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", withThumbnail).header("X-Photo-Accel", "on"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Accel-Redirect", "/internal/photos/" + thumbnailName))
        .andExpect(header().string("Cache-Control", "private, max-age=300"));
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", withoutThumbnail).header("X-Photo-Accel", "on"))
        .andExpect(status().isOk())
        .andExpect(
            header().string("X-Accel-Redirect", "/internal/photos/" + storedNameOf(otherId)));
  }

  @Test
  @DisplayName("[JOB-02] nginx를 거쳐도 볼 수 없는 공고의 사진은 404이고 ETag가 맞으면 304이며 둘 다 X-Accel-Redirect가 없다")
  void proxiedRequestKeepsPermissionAndEtag() throws Exception {
    long hidden = storedPng(job("HIDDEN"));
    long open = storedPng(job("OPEN"));
    String etag = "\"" + open + "-" + ImageBytes.PNG.length + "\"";

    mockMvc
        .perform(get("/api/files/{id}", hidden).header("X-Photo-Accel", "on"))
        .andExpect(status().isNotFound())
        .andExpect(header().doesNotExist("X-Accel-Redirect"));
    mockMvc
        .perform(
            get("/api/files/{id}", open)
                .header("X-Photo-Accel", "on")
                .header("If-None-Match", etag))
        .andExpect(status().isNotModified())
        .andExpect(header().doesNotExist("X-Accel-Redirect"));
  }

  @Test
  @DisplayName("[JOB-02] X-Photo-Accel이 on이 아니면 backend가 사진을 직접 보낸다")
  void otherAccelValueSendsBody() throws Exception {
    long fileId = storedPng(job("OPEN"));

    mockMvc
        .perform(get("/api/files/{id}", fileId).header("X-Photo-Accel", "off"))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("X-Accel-Redirect"))
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] (E-05) 작성자가 SUSPENDED인 공고의 사진은 비로그인이 조회하면 404이고 관리자는 200이다")
  void suspendedPostersFileIsOnlyForAdmin() throws Exception {
    long fileId = storedPng(job("OPEN"));
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login("admin@farm.com");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc.perform(get("/api/files/{id}", fileId)).andExpect(status().isNotFound());
    mockMvc.perform(get("/api/files/{id}", fileId).session(admin)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[JOB-02] (E-33) 가려진 공고의 사진은 그 공고에 진행 중 지원이 있는 회원만 200이고 다른 회원과 비로그인은 404다")
  void blindedFileIsOnlyForParticipants() throws Exception {
    job("OPEN");
    long id = job("OPEN");
    long fileId = storedPng(id);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", created(), id);
    long applicantId = MemberFixture.insert(jdbc, encoder, "applicant@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, id, applicantId, "APPLIED");

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).session(login("applicant@farm.com")))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).session(other))
        .andExpect(status().isNotFound());
    mockMvc.perform(get("/api/files/{id}/thumbnail", fileId)).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("[JOB-02] HIDDEN 공고의 사진을 비로그인이 조회하면 404 NOT_FOUND이고 작성자는 200이다")
  void hiddenFileIsOnlyForPoster() throws Exception {
    long id = job("HIDDEN");
    long fileId = storedPng(id);

    mockMvc
        .perform(get("/api/files/{id}", fileId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/files/{id}", fileId).session(poster))
        .andExpect(status().isOk())
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] 없는 fileId를 조회하면 404 NOT_FOUND다")
  void missingFileIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/files/{id}", Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] job_post_file 행은 있고 디스크 파일이 지워진 사진을 조회하면 404 NOT_FOUND다")
  void fileMissingOnDiskIsNotFound() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    Files.delete(UPLOAD_DIR.resolve(storedNameOf(id)));

    mockMvc
        .perform(get("/api/files/{id}", fileId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] 파일 확인 직후 디스크 파일이 지워져도 조회는 404 NOT_FOUND다")
  void fileDeletedAfterLoadIsNotFound() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    doAnswer(
            invocation -> {
              Resource resource = (Resource) invocation.callRealMethod();
              Files.delete(resource.getFile().toPath());
              return resource;
            })
        .when(fileStorage)
        .load(any());

    mockMvc
        .perform(get("/api/files/{id}", fileId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] 실제 JPEG 사진을 올린 뒤 썸네일을 조회하면 200 image/jpeg이고 긴 변이 256px이다")
  void uploadedJpegHasThumbnail() throws Exception {
    long id = job("OPEN");
    upload(id, poster, "photo.jpg", TestImages.jpeg(1200, 800)).andExpect(status().isCreated());
    long fileId =
        jdbc.queryForObject("SELECT id FROM job_post_file WHERE job_post_id = ?", Long.class, id);

    byte[] body =
        mockMvc
            .perform(get("/api/files/{id}/thumbnail", fileId))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/jpeg"))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    BufferedImage image = ImageIO.read(new ByteArrayInputStream(body));
    assertThat(Math.max(image.getWidth(), image.getHeight())).isEqualTo(256);
  }

  @Test
  @DisplayName("[JOB-02] 썸네일이 없는 기존 사진은 원본 바이트로 200이다")
  void thumbnailFallsBackToOriginal() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "image/png"))
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] HIDDEN 공고의 썸네일은 비로그인이 조회하면 404이고 작성자는 200이다")
  void hiddenThumbnailIsOnlyForPoster() throws Exception {
    long id = job("HIDDEN");
    long fileId = storedPng(id);

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).session(poster))
        .andExpect(status().isOk())
        .andExpect(content().bytes(ImageBytes.PNG));
  }

  @Test
  @DisplayName("[JOB-02] 없는 fileId의 썸네일을 조회하면 404 NOT_FOUND다")
  void missingThumbnailFileIdIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] job_post_file 행은 있고 디스크에 파일이 없는 사진의 썸네일은 404 NOT_FOUND다")
  void thumbnailForFileMissingOnDiskIsNotFound() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);
    Files.delete(UPLOAD_DIR.resolve(storedNameOf(id)));

    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-02] GPS 표식이 든 JPEG를 API로 올린 뒤 비로그인이 받은 원본과 썸네일에 표식이 없다")
  void uploadedJpegDropsMetadataForOriginalAndThumbnail() throws Exception {
    long id = job("OPEN");
    upload(id, poster, "gps.jpg", jpegWithGpsMarker()).andExpect(status().isCreated());
    long fileId =
        jdbc.queryForObject("SELECT id FROM job_post_file WHERE job_post_id = ?", Long.class, id);
    String storedName = storedNameOf(id);
    byte[] marker = "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII);
    byte[] stored = Files.readAllBytes(UPLOAD_DIR.resolve(storedName));
    long dbSize =
        jdbc.queryForObject(
            "SELECT size_bytes FROM job_post_file WHERE id = ?", Long.class, fileId);

    assertThat(contains(stored, marker)).isFalse();
    assertThat(dbSize).isEqualTo(stored.length);
    assertThat(Files.exists(UPLOAD_DIR.resolve(storedName + "-thumb"))).isTrue();

    byte[] original =
        mockMvc
            .perform(get("/api/files/{id}", fileId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    byte[] thumbnail =
        mockMvc
            .perform(get("/api/files/{id}/thumbnail", fileId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(contains(original, marker)).isFalse();
    assertThat(contains(thumbnail, marker)).isFalse();
  }

  @Test
  @DisplayName("[JOB-02] 진행 중 지원이 없는 OPEN 공고의 사진을 작성자가 삭제하면 상태는 OPEN 그대로다")
  void deleteFromOpenJobKeepsOpen() throws Exception {
    long id = job("OPEN");
    long fileId = storedPng(id);

    deleteFile(id, fileId, poster).andExpect(status().isNoContent());

    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[JOB-02] multipart가 아닌 본문으로 사진을 올리면 415 UNSUPPORTED_MEDIA_TYPE이다")
  void nonMultipartUploadIsUnsupportedMediaType() throws Exception {
    long id = job("OPEN");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/files", id))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
  }

  @Test
  @DisplayName("[JOB-02] 원본 이름이 ../../x.png인 업로드는 stored_name이 UUID이고 UPLOAD_DIR 밖에 파일이 생기지 않는다")
  void traversalNameIsNeutralized() throws Exception {
    long id = job("OPEN");

    upload(id, poster, "../../x.png", ImageBytes.PNG)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.originalName").value("x.png"));

    String storedName =
        jdbc.queryForObject(
            "SELECT stored_name FROM job_post_file WHERE job_post_id = ?", String.class, id);
    assertThat(UUID.fromString(storedName)).isNotNull();
    assertThat(diskFiles()).isEqualTo(1);
    assertThat(Files.exists(UPLOAD_DIR.getParent().resolve("x.png"))).isFalse();
    assertThat(Files.exists(UPLOAD_DIR.resolve("x.png"))).isFalse();
  }

  private void wrapLoadedResourceInClosable(long jobId, AtomicBoolean closed) throws IOException {
    String storedName = storedNameOf(jobId);
    doAnswer(invocation ->
            new FileSystemResource(UPLOAD_DIR.resolve(storedName)) {
              @Override
              public InputStream getInputStream() throws IOException {
                return new FilterInputStream(super.getInputStream()) {
                  @Override
                  public void close() throws IOException {
                    closed.set(true);
                    super.close();
                  }
                };
              }
            })
        .when(fileStorage)
        .load(any());
  }

  private static void assertSingleCacheHeaders(MvcResult result, String etag) {
    assertThat(result.getResponse().getHeaders("ETag")).containsExactly(etag);
    assertThat(result.getResponse().getHeaders("Cache-Control"))
        .containsExactly("private, no-cache");
  }

  private static byte[] jpegWithGpsMarker() {
    byte[] jpeg = TestImages.jpeg(1200, 800);
    byte[] payload = "Exif\0\0GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII);
    byte[] segment = new byte[4 + payload.length];
    segment[0] = (byte) 0xFF;
    segment[1] = (byte) 0xE1;
    int segmentLength = payload.length + 2;
    segment[2] = (byte) (segmentLength >>> 8);
    segment[3] = (byte) segmentLength;
    System.arraycopy(payload, 0, segment, 4, payload.length);
    int length = ((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF);
    int insertAt = 4 + length;
    byte[] result = new byte[jpeg.length + segment.length];
    System.arraycopy(jpeg, 0, result, 0, insertAt);
    System.arraycopy(segment, 0, result, insertAt, segment.length);
    System.arraycopy(jpeg, insertAt, result, insertAt + segment.length, jpeg.length - insertAt);
    return result;
  }

  @Test
  @DisplayName("[JOB-02] 내 다른 공고의 사진과 올릴 사진의 합이 회원당 한도를 넘으면 409 PHOTO_QUOTA이고 저장하지 않는다")
  void uploadOverMemberQuotaIsRejected() throws Exception {
    usedBytes(posterId, JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX - ImageBytes.PNG.length + 1);
    long id = job("OPEN");

    upload(id, poster, "a.png", ImageBytes.PNG)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PHOTO_QUOTA"));

    assertThat(filesOf(id)).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 내 사진과 올릴 사진의 합이 회원당 한도와 같으면 201이다")
  void uploadReachingMemberQuotaIsAllowed() throws Exception {
    usedBytes(posterId, JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX - ImageBytes.PNG.length);
    long id = job("OPEN");

    upload(id, poster, "a.png", ImageBytes.PNG).andExpect(status().isCreated());

    assertThat(filesOf(id)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] 다른 회원의 사진이 회원당 한도만큼 있어도 내 업로드는 201이다")
  void otherMembersPhotosAreNotCounted() throws Exception {
    long otherId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'other@farm.com'", Long.class);
    usedBytes(otherId, JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX);
    long id = job("OPEN");

    upload(id, poster, "a.png", ImageBytes.PNG).andExpect(status().isCreated());
  }

  private void usedBytes(long memberId, long bytes) {
    long jobId =
        JobFixture.insert(jdbc, memberId, "COMPLETED", created(), List.of(today.minusDays(3)));
    long fileId = JobFixture.insertFile(jdbc, jobId, UUID.randomUUID().toString());
    jdbc.update("UPDATE job_post_file SET size_bytes = ? WHERE id = ?", bytes, fileId);
  }

  private static boolean contains(byte[] haystack, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= haystack.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (haystack[i + j] != needle[j]) continue outer;
      }
      return true;
    }
    return false;
  }

  private String storedNameOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT stored_name FROM job_post_file WHERE job_post_id = ?", String.class, jobId);
  }

  private long storedPng(long jobId) throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(storedName), ImageBytes.PNG);
    return JobFixture.insertFile(jdbc, jobId, storedName);
  }

  private long storedPngWithThumbnail(long jobId) throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(storedName), new byte[] {9, 9, 9});
    Files.write(UPLOAD_DIR.resolve(storedName + "-thumb"), ImageBytes.PNG);
    return JobFixture.insertFile(jdbc, jobId, storedName);
  }

  private long job(String status) {
    return JobFixture.insert(jdbc, posterId, status, created(), List.of(today.plusDays(10)));
  }

  private LocalDateTime created() {
    return LocalDateTime.of(2031, 3, 1, 9, 0);
  }

  private ResultActions upload(long jobId, MockHttpSession session, String name, byte[] bytes)
      throws Exception {
    return mockMvc.perform(
        withToken(
                multipart("/api/jobs/{id}/files", jobId)
                    .file(new MockMultipartFile("file", name, "application/octet-stream", bytes)))
            .session(session));
  }

  private ResultActions deleteFile(long jobId, long fileId, MockHttpSession session)
      throws Exception {
    return mockMvc.perform(
        withToken(delete("/api/jobs/{id}/files/{fileId}", jobId, fileId)).session(session));
  }

  private int filesOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?", Integer.class, jobId);
  }

  private long diskFiles() throws IOException {
    try (Stream<Path> paths = Files.list(UPLOAD_DIR)) {
      return paths.count();
    }
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
