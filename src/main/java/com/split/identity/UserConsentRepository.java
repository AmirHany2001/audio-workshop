package com.split.identity;

import org.springframework.data.jpa.repository.JpaRepository;

interface UserConsentRepository extends JpaRepository<UserConsent, Long> {
}
