package com.jonbrix.inventory.shared.settings.repository;

import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data repository for {@link SystemSetting}, keyed by the setting name.
 * Settings are looked up directly by their string key.
 */
@Repository
public interface SystemSettingRepository extends JpaRepository<SystemSetting, String> {
}
