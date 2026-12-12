package com.example.sqlagent.datasource;

import org.springframework.data.repository.CrudRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DataSourceConfigRepository extends CrudRepository<DataSourceConfig, Long> {
    @Query("""
            select config
            from DataSourceConfig config
            where config.user.userId = :userId
            """)
    List<DataSourceConfig> findByUserId(@Param("userId") Long userId);

    //数据源所有者查询，防止用户通过别人数据源ID执行SQL
    @Query("""
            select config
            from DataSourceConfig config
            where config.id = :id
              and config.user.userId = :userId
            """)
    Optional<DataSourceConfig> findByIdAndUserId(
            @Param("id") Long id,
            @Param("userId") Long userId
    );
}
