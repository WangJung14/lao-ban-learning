package com.laoban.content.application.model;
import java.util.List;
public record ContentPage<T>(List<T> items,int page,int size,long totalElements,long totalPages){
    public static <T> ContentPage<T> of(List<T> items,int page,int size,long total){
        return new ContentPage<>(List.copyOf(items),page,size,total,(total+size-1)/size);
    }
}
