package com.cabex.backend.contact.repository;

import com.cabex.backend.contact.entity.ContactPersonnel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ContactPersonnelRepository extends JpaRepository<ContactPersonnel, Integer> {

    boolean existsByEmailIgnoreCase(String email);

    Optional<ContactPersonnel> findByEmailIgnoreCase(String email);

    Optional<ContactPersonnel> findByIdAndActifTrue(Integer id);

    List<ContactPersonnel> findByActifTrueOrderByNomAsc();

    Page<ContactPersonnel> findByActifOrderByNomAsc(Boolean actif, Pageable pageable);

    Page<ContactPersonnel> findByNomContainingIgnoreCaseOrEmailContainingIgnoreCase(
            String nom, String email, Pageable pageable);
}
