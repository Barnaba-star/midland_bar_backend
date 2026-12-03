package com.midland.bar.Bar.Catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface CatalogScaleRepository extends JpaRepository<CatalogScale, String> {

    @Query("SELECT s FROM CatalogScale s WHERE s.isActive = true ORDER BY LOWER(s.name)")
    List<CatalogScale> findAllSorted();
}
