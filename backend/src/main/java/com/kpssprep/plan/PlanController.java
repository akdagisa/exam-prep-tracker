package com.kpssprep.plan;

import com.kpssprep.plan.PlanDtos.Forecast;
import com.kpssprep.plan.PlanDtos.PlanRequest;
import com.kpssprep.plan.PlanDtos.PlanResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/plan")
public class PlanController {

    private final PlanService service;

    public PlanController(PlanService service) {
        this.service = service;
    }

    /** Plan yoksa 204. */
    @GetMapping
    public ResponseEntity<PlanResponse> get() {
        return service.get().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/preview")
    public Forecast preview(@Valid @RequestBody PlanRequest request) {
        return service.preview(request);
    }

    @PutMapping
    public PlanResponse save(@Valid @RequestBody PlanRequest request) {
        return service.save(request);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete() {
        service.delete();
    }
}
