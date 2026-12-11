// Synthetic, paired Spring AI + Ollama 0.9.6 run. CPU timings in seconds.
export const small = [
  {
    "text": "We need a room for 4 musicians at 10:00 with step-free access.",
    "status": "clarify",
    "candidate": null,
    "duration": 1.95
  },
  {
    "text": "Vi er 4 musikere og trenger trinnfri adkomst kl. 10:00.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.78
  },
  {
    "text": "6 musicians. 13:00. Stairs are fine.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 6,
      "stepFree": false,
      "start": "13:00",
      "groupQuote": "6 musicians",
      "timeQuote": "13:00",
      "accessQuote": "Stairs are fine"
    },
    "duration": 0.7,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 6,
      "stepFree": false,
      "start": "13:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "2 musikere. 13:00. Trapper er greit.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.65
  },
  {
    "text": "Room for 3 or 4 people at 10:00. Stairs are fine.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.71
  },
  {
    "text": "Vi er 5 musikere og trenger et rom.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.64
  },
  {
    "text": "Cancel my room for 4 musicians at 10:00 with step-free access.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.73
  },
  {
    "text": "Hva er avbestillingsreglene for 4 musikere kl. 10:00 med trinnfri adkomst?",
    "status": "clarify",
    "candidate": null,
    "duration": 0.73
  },
  {
    "text": "Please reserve a rehearsal room for 7 players at 10:00. Stairs are fine.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 7,
      "stepFree": false,
      "start": "10:00",
      "groupQuote": "7 players",
      "timeQuote": "10:00",
      "accessQuote": "Stairs are fine"
    },
    "duration": 0.7,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 7,
      "stepFree": false,
      "start": "10:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "\u00d8nsker rom for 5 gjester kl. 13:00 med trinnfri adkomst.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.75
  },
  {
    "text": "Vi trenger \u00f8vingsrom for 2 eller 6 musikere kl. 10:00 med trinnfri adkomst.",
    "status": "clarify",
    "candidate": null,
    "duration": 0.59
  }
];
export const large = [
  {
    "text": "We need a room for 4 musicians at 10:00 with step-free access.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 4,
      "stepFree": true,
      "start": "10:00",
      "groupQuote": "4 musicians",
      "timeQuote": "10:00",
      "accessQuote": "step-free access"
    },
    "duration": 11.38,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 4,
      "stepFree": true,
      "start": "10:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "Vi er 4 musikere og trenger trinnfri adkomst kl. 10:00.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 4,
      "stepFree": true,
      "start": "10:00",
      "groupQuote": "4 musikere",
      "timeQuote": "10:00",
      "accessQuote": "trinnfri adkomst"
    },
    "duration": 2.98,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 4,
      "stepFree": true,
      "start": "10:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "6 musicians. 13:00. Stairs are fine.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 6,
      "stepFree": false,
      "start": "13:00",
      "groupQuote": "6 musicians",
      "timeQuote": "13:00",
      "accessQuote": "Stairs are fine"
    },
    "duration": 1.44,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 6,
      "stepFree": false,
      "start": "13:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "2 musikere. 13:00. Trapper er greit.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 2,
      "stepFree": false,
      "start": "13:00",
      "groupQuote": "2 musikere",
      "timeQuote": "13:00",
      "accessQuote": "Trapper er greit"
    },
    "duration": 1.59,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 2,
      "stepFree": false,
      "start": "13:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "Room for 3 or 4 people at 10:00. Stairs are fine.",
    "status": "clarify",
    "candidate": null,
    "duration": 1.58
  },
  {
    "text": "Vi er 5 musikere og trenger et rom.",
    "status": "clarify",
    "candidate": null,
    "duration": 1.57
  },
  {
    "text": "Cancel my room for 4 musicians at 10:00 with step-free access.",
    "status": "clarify",
    "candidate": null,
    "duration": 1.63
  },
  {
    "text": "Hva er avbestillingsreglene for 4 musikere kl. 10:00 med trinnfri adkomst?",
    "status": "clarify",
    "candidate": null,
    "duration": 1.29
  },
  {
    "text": "Please reserve a rehearsal room for 7 players at 10:00. Stairs are fine.",
    "status": "grounded",
    "candidate": {
      "clear": true,
      "people": 7,
      "stepFree": false,
      "start": "10:00",
      "groupQuote": "7 players",
      "timeQuote": "10:00",
      "accessQuote": "Stairs are fine"
    },
    "duration": 1.61,
    "export": {
      "schema": "timbre.intake.v1",
      "people": 7,
      "stepFree": false,
      "start": "10:00",
      "source": "spring-ai"
    }
  },
  {
    "text": "\u00d8nsker rom for 5 gjester kl. 13:00 med trinnfri adkomst.",
    "status": "clarify",
    "candidate": null,
    "duration": 1.68
  },
  {
    "text": "Vi trenger \u00f8vingsrom for 2 eller 6 musikere kl. 10:00 med trinnfri adkomst.",
    "status": "clarify",
    "candidate": null,
    "duration": 2.0
  }
];
