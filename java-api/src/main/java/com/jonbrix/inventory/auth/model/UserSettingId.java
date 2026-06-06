package com.jonbrix.inventory.auth.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.*;

import java.io.Serializable;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class UserSettingId implements Serializable {

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "setting_key", length = 100)
    private String settingKey;
}
