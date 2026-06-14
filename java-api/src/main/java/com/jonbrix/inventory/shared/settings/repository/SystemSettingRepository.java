package com.jonbrix.inventory.shared.settings.repository;

import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SystemSettingRepository extends JpaRepository<SystemSetting, String> {
}
