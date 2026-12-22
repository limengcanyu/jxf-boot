package org.asura.neo4j.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.neo4j.core.schema.GeneratedValue;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Node
public class Movie {

    @Id
    @GeneratedValue
    private Long id;

    @EqualsAndHashCode.Include
    private String title;

    @EqualsAndHashCode.Include
    private String released;

    public Movie() {
    }

    public Movie(String title, String released) {
        this.title = title;
        this.released = released;
    }
}
