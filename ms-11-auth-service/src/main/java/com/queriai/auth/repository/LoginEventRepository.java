package com.queriai.auth.repository;

import com.queriai.auth.model.LoginEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LoginEventRepository extends JpaRepository<LoginEvent, Long> {
    Page<LoginEvent> findByUsernameOrderByCreatedAtDesc(String username, Pageable pageable);
}
