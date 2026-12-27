/*
  AP-IDE multi-platform reference smoke sketch.

  This deliberately small fixture exercises the selected core's compile recipe.
  It is not tied to a single board family; LED_BUILTIN must be defined by the
  selected board core. Successful desktop builds do not prove Android runtime
  compatibility or physical upload support.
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
