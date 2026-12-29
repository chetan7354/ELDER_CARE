package com.carecircle.api.breakfree;

import com.carecircle.api.breakfree.BreakFreeDtos.*;
import com.carecircle.api.identity.CurrentUserService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/breakfree")
public class BreakFreeController {
    private final BreakFreeService service;
    private final CurrentUserService current;

    public BreakFreeController(BreakFreeService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping
    public BreakFreeView view() {
        return service.view(current.require());
    }

    @PostMapping("/consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void agree(@Valid @RequestBody ConsentRequest req) {
        service.agree(current.require(), req);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw() {
        service.withdrawAndErase(current.require());
    }

    @PostMapping("/habits")
    @ResponseStatus(HttpStatus.CREATED)
    public HabitView addHabit(@Valid @RequestBody HabitRequest req) {
        return service.addHabit(current.require(), req);
    }

    @DeleteMapping("/habits/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteHabit(@PathVariable UUID id) {
        service.deleteHabit(current.require(), id);
    }

    @PutMapping("/habits/{id}/days/{day}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void tickHabit(@PathVariable UUID id, @PathVariable LocalDate day) {
        service.setHabitDay(current.require(), id, day, true);
    }

    @DeleteMapping("/habits/{id}/days/{day}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void untickHabit(@PathVariable UUID id, @PathVariable LocalDate day) {
        service.setHabitDay(current.require(), id, day, false);
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskView addTask(@Valid @RequestBody TaskRequest req) {
        return service.addTask(current.require(), req);
    }

    @PutMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setTaskDone(@PathVariable UUID id, @Valid @RequestBody TaskDone req) {
        service.setTaskDone(current.require(), id, req.done());
    }

    @DeleteMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTask(@PathVariable UUID id) {
        service.deleteTask(current.require(), id);
    }

    @PostMapping("/focus")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addFocus(@Valid @RequestBody FocusRequest req) {
        service.addFocus(current.require(), req);
    }

    @PutMapping("/screen-goal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setScreenGoal(@Valid @RequestBody ScreenMinutes req) {
        service.setScreenGoal(current.require(), req);
    }

    @DeleteMapping("/screen-goal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeScreenGoal() {
        service.removeScreenGoal(current.require());
    }

    @PutMapping("/screen-days/{day}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setScreenDay(@PathVariable LocalDate day, @Valid @RequestBody ScreenMinutes req) {
        service.setScreenDay(current.require(), day, req);
    }
}
