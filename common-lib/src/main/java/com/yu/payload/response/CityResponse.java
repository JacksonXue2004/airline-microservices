package com.yu.payload.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CityResponse {
    private Long id;
    private String name;
    private String cityCode;
    private String cityName;
    private String countryName;
    private String countryCode;
    private String regionCode;
    private String timeZoneOffset;
}
