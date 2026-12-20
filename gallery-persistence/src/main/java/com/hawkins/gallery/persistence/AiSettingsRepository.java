package com.hawkins.gallery.persistence;

import com.hawkins.gallery.domain.AiSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AiSettingsRepository extends JpaRepository<AiSettings, String> {
}