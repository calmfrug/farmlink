package com.farmlink.common.security;

import java.io.Serializable;

public record LoginMember(
    Long id,
    String memberType,
    int credentialVersion,
    boolean passwordChangeRequired,
    boolean otpSetupRequired)
    implements Serializable {}
