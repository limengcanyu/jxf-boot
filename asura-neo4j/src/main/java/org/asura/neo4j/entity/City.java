package org.asura.neo4j.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.neo4j.core.schema.GeneratedValue;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Property;

import java.io.Serializable;

@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Node
public class City implements Serializable {

    @Id
    @GeneratedValue
    private Long id;

    @EqualsAndHashCode.Include
    @Property(name = "name")
    private String name;

    @EqualsAndHashCode.Include
    @Property(name = "state")
    private String state;

    public City() {
    }

    public City(String name, String state) {
        this.name = name;
        this.state = state;
    }

}
