package com.farmlink.common.file;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/** 업로드 파일 저장소. 검사(validate)와 저장(store)을 나눠 부를 수 있다. */
public interface FileStorage {

  /** 확장자와 매직 바이트가 모두 사진 형식이고 서로 같은지 검사한다. 위반은 400 FILE_INVALID. 저장하지 않는다. */
  ValidatedFile validate(MultipartFile file);

  /** 검사를 통과한 파일을 UUID 이름으로 저장한다. */
  StoredFile store(ValidatedFile file);

  default StoredFile save(MultipartFile file) {
    return store(validate(file));
  }

  /** 저장 이름으로 읽는다. 없거나 업로드 디렉터리 밖이면 404 NOT_FOUND. */
  Resource load(String storedName);

  /** 저장 이름으로 지운다. 없거나 업로드 디렉터리 밖이면 아무것도 하지 않는다. */
  void delete(String storedName);
}
