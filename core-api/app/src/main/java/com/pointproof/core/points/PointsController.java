package com.pointproof.core.points;

import com.pointproof.core.points.PointsService.Lot;
import com.pointproof.core.points.PointsService.NewLot;
import com.pointproof.core.security.CurrentUser;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** F10: the points a user holds and when they expire. Signed-in users only. */
@RestController
public class PointsController {

    private final PointsService points;

    public PointsController(PointsService points) {
        this.points = points;
    }

    @GetMapping("/api/v1/me/points")
    public List<Lot> list() {
        return points.list(CurrentUser.id());
    }

    @PostMapping("/api/v1/me/points")
    @ResponseStatus(HttpStatus.CREATED)
    public Lot add(@RequestBody NewLot body) {
        return points.add(CurrentUser.id(), body);
    }

    @DeleteMapping("/api/v1/me/points/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) {
        points.remove(CurrentUser.id(), id);
    }
}
