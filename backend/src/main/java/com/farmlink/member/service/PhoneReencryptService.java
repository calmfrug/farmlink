package com.farmlink.member.service;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.domain.StoredPhone;
import com.farmlink.member.mapper.MemberMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PhoneReencryptService {

  private final MemberMapper mapper;
  private final PhoneCipher cipher;

  public PhoneReencryptService(MemberMapper mapper, PhoneCipher cipher) {
    this.mapper = mapper;
    this.cipher = cipher;
  }

  @Transactional(readOnly = true)
  public List<StoredPhone> findTargets(long lastId, int limit) {
    return mapper.findPhoneReencryptTargets(lastId, cipher.activePrefix(), limit);
  }

  @Transactional
  public boolean reencrypt(StoredPhone target) {
    String newPhone = cipher.encrypt(cipher.decrypt(target.phone()));
    return mapper.reencryptPhone(target.id(), newPhone, target.phone()) == 1;
  }
}
