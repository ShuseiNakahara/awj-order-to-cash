package com.awj.o2c.config;

import com.awj.o2c.O2cApplication;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.CurrentPrincipal;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.transaction.annotation.Transactional;

@Configuration
@EnableJpaAuditing(auditorAwareRef = "currentUser", dateTimeProviderRef = "clock")
@EnableJpaRepositories(
    basePackageClasses = O2cApplication.class,
    repositoryBaseClass = JpaConfig.PersistingRepository.class)
public class JpaConfig {

  /** created_by / updated_by に記録する操作者。 */
  @Bean
  AuditorAware<String> currentUser() {
    return () -> Optional.of(CurrentPrincipal.get().name());
  }

  @Bean
  DateTimeProvider clock() {
    return () -> Optional.of(BusinessCalendar.now());
  }

  /**
   * save を persist だけで実装する。標準の実装は、保存済みのエンティティを merge し、新しい明細を複製する。 このアプリケーションは、切り離したエンティティを保存しない。
   */
  static class PersistingRepository<T, ID> extends SimpleJpaRepository<T, ID> {
    private final EntityManager em;

    PersistingRepository(JpaEntityInformation<T, ?> entity, EntityManager em) {
      super(entity, em);
      this.em = em;
    }

    @Override
    @Transactional
    public <S extends T> S save(S entity) {
      em.persist(entity);
      return entity;
    }
  }
}
