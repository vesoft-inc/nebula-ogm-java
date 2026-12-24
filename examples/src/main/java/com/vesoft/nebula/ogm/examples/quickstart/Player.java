package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;

@NodeEntity
public class Player {
    @Id
    private Long id;
    private String name;
    private Integer age;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    @Override
    public String toString() {
        return "Player{" + "id=" + id + ", name='" + name + '\'' + ", age=" + age + '}';
    }
}
