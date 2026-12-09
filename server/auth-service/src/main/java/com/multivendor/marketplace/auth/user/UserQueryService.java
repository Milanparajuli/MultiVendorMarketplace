package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side for user listings (MyBatis). */
@Service
@RequiredArgsConstructor
public class UserQueryService {

    private final UserQueryMapper mapper;

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(String query, UserStatus status, Role role, QueryPage page) {
        String pattern = SqlLike.contains(query);
        return page.toResponse(mapper.search(pattern, status, role, page), mapper.count(pattern, status, role), UserResponse::from);
    }
}
