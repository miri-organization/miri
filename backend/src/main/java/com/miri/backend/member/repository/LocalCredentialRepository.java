package com.miri.backend.member.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.miri.backend.member.domain.LocalCredential;

public interface LocalCredentialRepository extends JpaRepository<LocalCredential, Long> {

	@Query("select c from LocalCredential c join fetch c.member m where m.email = :email")
	Optional<LocalCredential> findByMemberEmail(@Param("email") String email);

}
