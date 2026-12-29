package com.codersanket.agroassist.repository;

import com.codersanket.agroassist.entity.ActivityType;
import com.codersanket.agroassist.entity.FarmerActivity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FarmerActivityRepository extends JpaRepository<FarmerActivity, Long> {

    @Query("select count(activity) from FarmerActivity activity "
            + "where activity.farmer.publicId = :farmerId and activity.type = :type")
    long countForFarmerAndType(@Param("farmerId") UUID farmerId, @Param("type") ActivityType type);

    @Query("select activity from FarmerActivity activity "
            + "where activity.farmer.publicId = :farmerId order by activity.createdAt desc, activity.id desc")
    List<FarmerActivity> findRecentForFarmer(@Param("farmerId") UUID farmerId, Pageable pageable);
}
