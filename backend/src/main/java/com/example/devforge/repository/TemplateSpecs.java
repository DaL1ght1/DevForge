package com.example.devforge.repository;

import com.example.devforge.dto.TemplateFilter;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVisibility;
import jakarta.persistence.criteria.Subquery;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

public final class TemplateSpecs {

  private TemplateSpecs() {}

  public static Specification<AppTemplate> from(TemplateFilter filter) {
    return Specification.where(equal("framework", filter.framework()))
        .and(equal("buildTool", filter.buildTool()));
  }

  public static Specification<AppTemplate> language(TemplateLanguage language) {
    return equal("language", language);
  }

  /** Built-in templates and community templates an admin approved. */
  public static Specification<AppTemplate> shared() {
    return (root, _, cb) ->
        cb.or(
            cb.isNull(root.get("workspace")),
            cb.equal(root.get("visibility"), TemplateVisibility.PUBLIC));
  }

  public static Specification<AppTemplate> ownedBy(UUID workspaceId) {
    return (root, _, cb) -> cb.equal(root.get("workspace").get("id"), workspaceId);
  }

  /** Only templates whose current version is published, so a picker never offers a draft. */
  public static Specification<AppTemplate> usable() {
    return (root, query, cb) -> {
      Subquery<UUID> active = query.subquery(UUID.class);
      var version = active.from(TemplateVersion.class);
      active
          .select(version.get("id"))
          .where(cb.equal(version.get("template"), root), cb.isTrue(version.get("active")));
      return cb.exists(active);
    };
  }

  private static <T> Specification<AppTemplate> equal(String field, T value) {
    return (root, _, cb) -> value == null ? null : cb.equal(root.get(field), value);
  }
}
