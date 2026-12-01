package com.ureclive.urec_live_backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.entity.*;
import com.ureclive.urec_live_backend.repository.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in local demo ONLY: 160 unplaced machines and two accounts. Never modifies existing records. */
@Component
@Profile("map-demo")
@Order(200)
public class MapDemoInitializer implements ApplicationRunner {
    private final Environment env;
    private final ObjectMapper mapper;
    private final EquipmentRepository machines;
    private final ExerciseRepository exercises;
    private final GymRepository gyms;
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    public MapDemoInitializer(Environment env, ObjectMapper mapper,
            EquipmentRepository machines, ExerciseRepository exercises, GymRepository gyms,
            UserRepository users, RoleRepository roles, PasswordEncoder encoder) {
        this.env=env; this.mapper=mapper; this.machines=machines;
        this.exercises=exercises; this.gyms=gyms; this.users=users; this.roles=roles;
        this.encoder=encoder;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) throws Exception {
        String url = env.getProperty("spring.datasource.url", "");
        if (!url.startsWith("jdbc:h2:mem:") && !url.startsWith("jdbc:h2:file:") && !url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1)(:.*|/.*)"))
            throw new IllegalStateException("map-demo requires an isolated local database");
        var gym = gyms.findByName("UREC").orElseThrow();
        var definitions = mapper.readTree(new ClassPathResource("demo/university-gym.json").getInputStream());
        // The machines start unassigned: staff place them on the building floors (VenueFloorsInitializer)
        // in the admin's Floor Map. The file's illustrative floors and positions are no longer used.
        for (var def : definitions) {
            for (var m : def.get("machines")) {
                // Repeated starts preserve staff edits, removed machines and status changes.
                if (machines.findByCode(m.get("code").asText()).isPresent()) continue;
                var machine = new Equipment(m.get("code").asText(), m.get("name").asText(), m.get("status").asText(), null);
                machine.setGymId(gym.getId());
                var exercise = exercises.findByNameIgnoreCase(m.get("exercise").asText())
                        .orElseGet(() -> exercises.save(new Exercise(m.get("exercise").asText(),
                                def.get("floorNumber").asInt() == 3 ? "Cardio" :
                                m.get("name").asText().contains("Rack") || m.get("name").asText().contains("Leg Press") ? "Legs" :
                                m.get("name").asText().contains("Row") || m.get("name").asText().contains("Pulldown") ? "Back" : "Chest", null)));
                machine.getExercises().add(exercise);
                machines.save(machine);
            }
        }
        for (String name : new String[]{"mapmember", "mapadmin"}) {
            if (users.findByUsername(name).isPresent()) continue;
            var user = new User(name, name + "@example.com", encoder.encode("MapDemo2026!"));
            user.setConnectedGymId(gym.getId());
            user.addRole(roles.findByName("ROLE_USER").orElseGet(() -> roles.save(new Role("ROLE_USER"))));
            if (name.equals("mapadmin"))
                user.addRole(roles.findByName("ROLE_ADMIN").orElseGet(() -> roles.save(new Role("ROLE_ADMIN"))));
            users.save(user);
        }
    }
}
