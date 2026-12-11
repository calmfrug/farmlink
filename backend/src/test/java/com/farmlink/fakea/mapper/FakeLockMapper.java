package com.farmlink.fakea.mapper;

public interface FakeLockMapper {

  Long findByIdForUpdate(long id);

  Long findByIdForShare(long id);

  Long findById(long id);
}
