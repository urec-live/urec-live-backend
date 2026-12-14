package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.*;

/**
 * One copy of a machine type on a floor map ("Leg Curl Machine 1 #2"). Equipment rows are types, and
 * an admin places any number of numbered copies of one; the number is unique per type across floors.
 * Plain ids rather than relations, so listing copies is one query.
 */
@Entity
@Table(name = "equipment_placements",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_placement_equipment_copy", columnNames = {"equipment_id", "copy_number"}),
    indexes = @Index(name = "idx_placement_floor", columnList = "floor_plan_id"))
public class EquipmentPlacement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "equipment_id", nullable = false)
    private Long equipmentId;

    @Column(name = "copy_number", nullable = false)
    private Integer copyNumber;

    @Column(name = "floor_plan_id", nullable = false)
    private Long floorPlanId;

    @Column(name = "floor_x", nullable = false)
    private Double floorX;

    @Column(name = "floor_y", nullable = false)
    private Double floorY;

    /** The marker's width on the map, in floor pixels; null for the default (rows saved before sizes). */
    @Column(name = "floor_size")
    private Integer floorSize;

    protected EquipmentPlacement() {}

    public EquipmentPlacement(Long equipmentId, int copyNumber, Long floorPlanId, double floorX, double floorY, Integer floorSize) {
        this.equipmentId = equipmentId;
        this.copyNumber = copyNumber;
        this.floorPlanId = floorPlanId;
        this.floorX = floorX;
        this.floorY = floorY;
        this.floorSize = floorSize;
    }

    public Long getId() { return id; }
    public Long getEquipmentId() { return equipmentId; }
    public Integer getCopyNumber() { return copyNumber; }
    public Long getFloorPlanId() { return floorPlanId; }
    public Double getFloorX() { return floorX; }
    public Double getFloorY() { return floorY; }
    public Integer getFloorSize() { return floorSize; }

    private String assetTag;
    public String getAssetTag() { return assetTag; }
    public void setAssetTag(String value) { assetTag = value; }
}
