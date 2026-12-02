package com.smartcampus.visitor.repository;

import com.smartcampus.visitor.entity.VisitorPass;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VisitorPassRepository extends JpaRepository<VisitorPass, Long> {

    List<VisitorPass> findByHostIdAndStatusIn(Long hostId, List<String> statuses);

    // Used to stop one visitor from holding two active passes at the same time.
    List<VisitorPass> findByVisitorPhoneAndStatusIn(String visitorPhone, List<String> statuses);

    List<VisitorPass> findByVisitorNameIgnoreCaseAndStatusIn(String visitorName, List<String> statuses);
}
