package com.farmlink.common.security;

import java.io.Serializable;

public record LoginMember(Long id, String memberType) implements Serializable {}
