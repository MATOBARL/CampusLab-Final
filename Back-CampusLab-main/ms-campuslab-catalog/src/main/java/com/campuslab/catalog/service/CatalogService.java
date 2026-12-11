package com.campuslab.catalog.service;

import com.campuslab.catalog.dto.ResourceDTO;
import com.campuslab.catalog.entity.ResourceEntity;
import com.campuslab.catalog.repository.ResourceRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final ResourceRepository resourceRepository;

    @PostConstruct
    public void seedInitialData() {
        if (resourceRepository.count() == 0) {
            resourceRepository.save(new ResourceEntity("LAB-101", "Laboratorio de Redes y Telecomunicaciones", "LABORATORIO",
                    "Capacidad para 30 estudiantes con racks Cisco", true, 1));
            resourceRepository.save(new ResourceEntity("EQU-202", "Osciloscopio Digital Tektronix", "EQUIPO",
                    "Ancho de banda 100 MHz, 2 canales", true, 12));
            resourceRepository.save(new ResourceEntity("IMP-303", "Impresora 3D Creality Ender 3 Pro", "HERRAMIENTA",
                    "Área de impresión 220x220x250mm", false, 0));
        }
    }

    public List<ResourceDTO> getAllResources() {
        return resourceRepository.findAll().stream().map(this::toDTO).toList();
    }

    public Optional<ResourceDTO> getResourceById(String id) {
        return resourceRepository.findById(id).map(this::toDTO);
    }

    public ResourceDTO createResource(ResourceDTO resource) {
        String id = "RES-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        ResourceEntity entity = ResourceEntity.builder()
                .id(id)
                .name(resource.getName())
                .category(resource.getCategory())
                .description(resource.getDescription())
                .available(resource.isAvailable())
                .stock(resource.getStock())
                .build();

        return toDTO(resourceRepository.save(entity));
    }

    private ResourceDTO toDTO(ResourceEntity e) {
        return new ResourceDTO(
                e.getId(),
                e.getName(),
                e.getCategory(),
                e.getDescription(),
                e.isAvailable(),
                e.getStock()
        );
    }
}