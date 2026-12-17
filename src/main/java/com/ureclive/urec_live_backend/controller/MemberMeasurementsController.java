package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.service.MemberMeasurementsService;
import com.ureclive.urec_live_backend.service.MemberMeasurementsService.MeasurementRecord;
import com.ureclive.urec_live_backend.service.MemberMeasurementsService.WeightEntry;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/member-measurements")
public class MemberMeasurementsController {
    public record UpdateMeasurements(Double weightKg, Double heightCm, LocalDate date) {}

    private final MemberMeasurementsService measurements;

    public MemberMeasurementsController(MemberMeasurementsService measurements) {
        this.measurements = measurements;
    }

    @GetMapping
    public MeasurementRecord read(Authentication authentication, @RequestParam String username) {
        return measurements.read(accountId(authentication, username));
    }

    @PutMapping
    public MeasurementRecord update(Authentication authentication, @RequestParam String username,
                                    @RequestBody UpdateMeasurements request) {
        return measurements.update(accountId(authentication, username), request.weightKg(),
                request.heightCm(), request.date());
    }

    @PutMapping("/weigh-in")
    public MeasurementRecord weighIn(Authentication authentication, @RequestParam String username,
                                     @RequestBody WeightEntry entry) {
        return measurements.weighIn(accountId(authentication, username), entry);
    }

    @PutMapping("/legacy")
    public MeasurementRecord importLegacy(Authentication authentication, @RequestParam String username,
                                          @RequestBody MeasurementRecord record) {
        return measurements.importLegacy(accountId(authentication, username), record);
    }

    private static long accountId(Authentication authentication, String username) {
        if (authentication == null || !(authentication.getCredentials() instanceof Long id)
                || !authentication.getName().equals(username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return id;
    }
}
