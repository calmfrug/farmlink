package com.farmlink.member.service;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.domain.StoredHistoryChanges;
import com.farmlink.member.mapper.MemberHistoryMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HistoryPhoneReencryptService {

  private final MemberHistoryMapper mapper;
  private final PhoneCipher cipher;
  private final HistoryPhoneCipher historyPhoneCipher;

  public HistoryPhoneReencryptService(
      MemberHistoryMapper mapper, PhoneCipher cipher, HistoryPhoneCipher historyPhoneCipher) {
    this.mapper = mapper;
    this.cipher = cipher;
    this.historyPhoneCipher = historyPhoneCipher;
  }

  @Transactional(readOnly = true)
  public List<StoredHistoryChanges> findTargets(long lastId, int limit) {
    return mapper.findPhoneReencryptTargets(lastId, cipher.activePrefix(), limit);
  }

  @Transactional
  public boolean reencrypt(StoredHistoryChanges target) {
    String newChanges = historyPhoneCipher.encrypt(target.changes());
    return mapper.reencryptPhoneChanges(target.id(), newChanges, target.changes()) == 1;
  }
}
