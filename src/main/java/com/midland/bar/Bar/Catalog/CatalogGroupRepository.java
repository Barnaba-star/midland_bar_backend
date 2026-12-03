package com.midland.bar.Bar.Catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface CatalogGroupRepository extends JpaRepository<CatalogGroup, String> {

    @Query("SELECT g FROM CatalogGroup g WHERE g.isActive = true ORDER BY g.sortOrder, LOWER(g.name)")
    List<CatalogGroup> findAllSorted();
}
