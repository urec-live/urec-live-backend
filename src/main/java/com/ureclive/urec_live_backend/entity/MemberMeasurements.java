package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

@Entity
@Table(name = "member_measurements")
public class MemberMeasurements {
    @Id
    @Column(name = "user_id")
    private Long userId;

    @MapsId
    @OneToOne(optional = false)
    @JoinColumn(name = "user_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    private Double weightKg;
    private Double heightCm;

    @ElementCollection
    @CollectionTable(name = "member_weigh_ins", joinColumns = @JoinColumn(name = "user_id"),
            foreignKey = @ForeignKey(foreignKeyDefinition =
                    "foreign key (user_id) references member_measurements (user_id) on delete cascade"))
    @MapKeyColumn(name = "weighed_on")
    @Column(name = "weight_kg", nullable = false)
    private Map<LocalDate, Double> weightHistory = new TreeMap<>();

    protected MemberMeasurements() {}

    public MemberMeasurements(User user) {
        this.user = user;
    }

    public Double getWeightKg() { return weightKg; }
    public void setWeightKg(Double value) { weightKg = value; }
    public Double getHeightCm() { return heightCm; }
    public void setHeightCm(Double value) { heightCm = value; }
    public Map<LocalDate, Double> getWeightHistory() { return weightHistory; }
}
