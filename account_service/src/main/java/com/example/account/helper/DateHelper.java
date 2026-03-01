package com.example.account.helper;

import java.util.GregorianCalendar;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;

public class DateHelper {
        public static XMLGregorianCalendar getCurrentXMLGregorianCalendar() {
        try {
            return DatatypeFactory.newInstance()
                    .newXMLGregorianCalendar(new GregorianCalendar());
        } catch (DatatypeConfigurationException e) {
            throw new RuntimeException(e);
        }
    }

    public static XMLGregorianCalendar convertStringToXMLGregorianCalendar(String dateString) {
        try {
            return DatatypeFactory.newInstance()
                    .newXMLGregorianCalendar(dateString);
        } catch (DatatypeConfigurationException e) {
            throw new RuntimeException(e);
        }
    }
}
