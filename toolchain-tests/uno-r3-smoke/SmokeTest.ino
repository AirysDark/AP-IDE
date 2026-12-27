/*
  AP-IDE UNO R3 toolchain smoke test

  Acceptance fixture for the future Android-native AVR build pipeline.
  Expected board: Arduino Uno R3 (ATmega328P), Arduino AVR Boards core.
  Expected runtime behavior: built-in LED blinks at a one-second cadence.
*/

#ifndef LED_BUILTIN
#error "The selected board core must define LED_BUILTIN"
#endif

void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
}

void loop() {
  digitalWrite(LED_BUILTIN, HIGH);
  delay(500);
  digitalWrite(LED_BUILTIN, LOW);
  delay(500);
}
