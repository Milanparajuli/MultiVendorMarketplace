package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.kernel.security.Role;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** Read-only user queries. SQL in {@code resources/mapper/UserQueryMapper.xml}. */
@Mapper
public interface UserQueryMapper {

    List<UserRow> search(@Param("pattern") String pattern, @Param("status") UserStatus status, @Param("role") Role role,
                         @Param("page") QueryPage page);

    long count(@Param("pattern") String pattern, @Param("status") UserStatus status, @Param("role") Role role);
}
